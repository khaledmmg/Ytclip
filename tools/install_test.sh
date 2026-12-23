#!/usr/bin/env bash
#
# Installs the APK of a GitHub release on the Android emulator or device that adb is connected to, starts
# the app and checks that it keeps running and that its screens open.
#
#   tools/install_test.sh [tag]      the release to install; the latest release when no tag is given
#   tools/install_test.sh --apk FILE an APK that is already on this machine (what a build of a branch made)
#
# What it needs: adb (platform-tools), python3 and gh (GH_TOKEN, for the download). CI starts the emulator
# with reactivecircus/android-emulator-runner, see .github/workflows/install-test.yml.
#
# Why: the checks in tools/verify_apk.py read the APK, this one lets the package installer of a real
# Android install it. A release that the installer refuses ("The package appears to be invalid") or that
# dies at start-up (the crash of 12.0) must not reach a user. Since v13 it also looks at what the app
# does: the Rust core has to answer on the device, the engine has to become ready, and the download
# sheet and the three tabs have to open and take taps. The Settings tab, which the core describes, has
# to show its rows, open a dialog and filter the rows with its search box. The player, which the core
# puts over the screens, has to open for a file of the library, play it, pause and close.
#
# Every failure is written to the log, to the summary of the run and as an annotation of the job, so that
# it can be read without downloading the log.

set -euo pipefail
cd "$(dirname "$0")/.."

apk=""
tag=${1:-}
if [ "$tag" = "--apk" ]; then
    apk=${2:-}
    tag=$(sed -n 's/.*versionName *= *"\([^"]*\)".*/\1/p' app/build.gradle.kts | head -n 1)
    if [ -z "$apk" ] || [ ! -f "$apk" ] || [ -z "$tag" ]; then
        echo "usage: tools/install_test.sh [tag | --apk FILE]" >&2
        exit 2
    fi
    tag="$tag (built here)"
elif [ -z "$tag" ]; then
    tag=$(gh release view --json tagName --jq .tagName)
fi
dir=build/install-test/${tag%% *}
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

if [ -n "$apk" ]; then
    echo "== The file as built"
    ls -l "$apk"
    sha256sum "$apk"
else
    echo "== The file as published"
    gh release download "$tag" --pattern '*.apk' --pattern 'sha256sums.txt' --dir "$dir"
    apk=$(ls "$dir"/*.apk | head -n 1)
    ls -l "$apk"
    if [ -f "$dir/sha256sums.txt" ]; then
        (cd "$dir" && sha256sum -c sha256sums.txt)
    fi
fi

echo "== The device"
prop() { adb shell getprop "$1" | tr -d '\r'; }
say "Device: $(prop ro.product.model), Android $(prop ro.build.version.release) (API $(prop ro.build.version.sdk)), $(prop ro.product.cpu.abi), page size $(adb shell getconf PAGESIZE | tr -d '\r')"
size=$(adb shell wm size | tr -d '\r' | sed -n 's/^.*: \([0-9][0-9]*\)x\([0-9][0-9]*\).*$/\1 \2/p' | tail -n 1)
SW=${size% *}
SH=${size#* }
if [ -z "$SW" ] || [ -z "$SH" ]; then
    fail "The device does not tell the size of its screen." "$(adb shell wm size 2>&1 | tr -d '\r' || true)"
fi
say "Screen: ${SW}x${SH}"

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

echo "== A file for the library"
# The library of the Downloads tab shows the files YtClip itself saved in its folder: the app has no
# permission to read the files of other apps. A file of the test therefore has to belong to YtClip.
# The emulator records its screen while the settings of the device are scrolled up and down, so that
# the clip is a picture that moves. The media store gets a row for that name in the folder of the app
# with YtClip as its owner (the shell may say who owns a file), the picture is written into it, and
# the media store reads the file again. Nothing is downloaded: the player is checked with a file that
# is already there.
#
# A clip that is too short, or that holds only a few pictures (a screen that does not change gives the
# recorder nothing to take), is no file to judge a player with: it is taken again.

# What a clip holds: its length in seconds, how many pictures it has, how many of them begin a new
# picture (the others only change the one before), what its timeline adds up to, how many tracks it
# has and of what kind (v for pictures, a for sound), where its first and its last picture lie on
# that timeline, and where an edit list says they start. A recording whose pictures all lie in the
# first moments would play, but the player could not say where it is.
clip_info() {
    python3 - "$1" <<'PY' || true
import struct, sys
data = open(sys.argv[1], "rb").read()

def boxes(start, end):
    pos = start
    while pos + 8 <= end:
        size, kind = struct.unpack(">I4s", data[pos:pos + 8])
        head = 8
        if size == 1:
            size = struct.unpack(">Q", data[pos + 8:pos + 16])[0]
            head = 16
        elif size == 0:
            size = end - pos
        if size < head or pos + size > end:
            return
        yield kind.decode("latin1"), pos + head, pos + size
        pos += size

found = {}
tracks = []
track = None
def walk(start, end):
    global track
    for kind, a, b in boxes(start, end):
        if kind == "trak":
            track = {}
            tracks.append(track)
            walk(a, b)
            track = None
        elif kind in ("moov", "mdia", "minf", "stbl", "edts"):
            walk(a, b)
        else:
            (found if track is None else track).setdefault(kind, []).append(a)
walk(0, len(data))
seconds = 0
for a in found.get("mvhd", []):
    if data[a] == 0:
        scale, length = struct.unpack(">II", data[a + 12:a + 20])
    else:
        scale, length = struct.unpack(">IQ", data[a + 20:a + 32])
    if scale:
        seconds = max(seconds, length // scale)
def entries(where, kind, at):
    return max([struct.unpack(">I", data[a + at:a + at + 4])[0] for a in where.get(kind, [])] or [0])
pictures = max([entries(t, "stsz", 8) for t in tracks] or [0])
begins = max([entries(t, "stss", 4) for t in tracks] or [0])

def seconds_of(ticks, scale):
    return round(ticks / scale, 2) if scale else 0

timeline = 0
first = last = edit = 0
kinds = ""
for t in tracks:
    kinds += "".join(data[a + 8:a + 12].decode("latin1")[0] if data[a + 8:a + 12] in (b"vide", b"soun") else "?" for a in t.get("hdlr", []))
    if entries(t, "stsz", 8) < pictures:
        continue
    scale = 0
    for a in t.get("mdhd", []):
        if data[a] == 0:
            scale = struct.unpack(">I", data[a + 12:a + 16])[0]
        else:
            scale = struct.unpack(">I", data[a + 20:a + 24])[0]
    # the decode times of the samples, and the offsets that turn them into presentation times: an
    # entry of such a table is a count of samples and the time of each of them, and a file whose
    # pictures do not come at the same distance has several entries
    dts = []
    for a in t.get("stts", []):
        for i in range(min(struct.unpack(">I", data[a + 4:a + 8])[0], 100000)):
            n, d = struct.unpack(">II", data[a + 8 + 8 * i:a + 16 + 8 * i])
            dts += [d] * min(n, 100000)
    offs = []
    for a in t.get("ctts", []):
        for i in range(min(struct.unpack(">I", data[a + 4:a + 8])[0], 100000)):
            n = struct.unpack(">I", data[a + 8 + 8 * i:a + 12 + 8 * i])[0]
            o = struct.unpack(">I" if data[a] == 0 else ">i", data[a + 12 + 8 * i:a + 16 + 8 * i])[0]
            offs += [o] * min(n, 100000)
    if not dts or not scale:
        continue
    at = 0
    pts = []
    for i, d in enumerate(dts):
        pts.append(at + (offs[i] if i < len(offs) else 0))
        at += d
    for a in t.get("elst", []):
        # an entry is a duration and the time of the track it starts at (signed)
        edit = struct.unpack(">i", data[a + 12:a + 16])[0] if data[a] == 0 else struct.unpack(">q", data[a + 16:a + 24])[0]
    timeline, first, last, edit = seconds_of(at, scale), seconds_of(pts[0], scale), seconds_of(pts[-1], scale), seconds_of(edit, scale)
print(seconds, pictures, begins, timeline, len(tracks), kinds or "-", first, last, edit)
PY
}

adb shell svc power stayon true >/dev/null 2>&1 || true
# The screen must not go dark while it is taken: the recorder stops when it does.
adb shell settings put system screen_off_timeout 2147483647 >/dev/null 2>&1 || true
adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true

rec=/sdcard/Movies/ytclip-record.mp4
clip=""
info=""
for attempt in 1 2 3; do
    adb shell rm -f "$rec" >/dev/null 2>&1 || true
    adb shell am start -a android.settings.SETTINGS >/dev/null 2>&1 || true
    sleep 3
    adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
    # Keep the fallback clip as long as the generated one: the player checks can take longer than
    # twenty seconds while uiautomator waits for a playing screen to become idle.
    adb shell screenrecord --time-limit 60 --size 320x240 "$rec" >/dev/null 2>&1 &
    taking=$!
    for move in $(seq 1 36); do
        sleep 1
        if [ $((move % 2)) -eq 0 ]; then
            adb shell input swipe $((SW / 2)) $((SH * 70 / 100)) $((SW / 2)) $((SH * 30 / 100)) 600 >/dev/null 2>&1 || true
        else
            adb shell input swipe $((SW / 2)) $((SH * 30 / 100)) $((SW / 2)) $((SH * 70 / 100)) 600 >/dev/null 2>&1 || true
        fi
    done
    wait "$taking" || true
    # YtClip comes back to the front, also when the settings of the device could not be opened.
    adb shell am start -n com.khaledmmg.ytclip/.MainActivity >/dev/null 2>&1 || true
    if adb pull "$rec" "$dir/ytclip-record.mp4" >/dev/null 2>&1 && [ -s "$dir/ytclip-record.mp4" ]; then
        info=$(clip_info "$dir/ytclip-record.mp4")
        say "The clip recorded (attempt $attempt): $info (seconds, pictures, pictures that begin a new one, its timeline, tracks and kinds, first picture, last picture, where an edit list starts it)"
        secs=""
        pics=""
        read -r secs pics begins <<<"$info" || true
        if [ "${secs:-0}" -ge 12 ] && [ "${pics:-0}" -ge 60 ]; then clip=$info; break; fi
    else
        say "The emulator recorded no clip (attempt $attempt)."
    fi
done
if [ -z "$clip" ]; then
    fail "The emulator did not record a clip that is long enough for the test." "the last clip: ${info:-none}
$(adb shell ls -l "$rec" 2>&1 | tr -d '\r' || true)"
fi
# When the runner has ffmpeg, the player gets a clip made with it instead of the recording: a test
# pattern of fifteen pictures a second, a new picture every second, sixty seconds long and without
# sound. Its pictures lie where they say they do, which a recording of the emulator's screen need not.
# The extra length keeps a slow emulator dump from letting the file finish during the player checks.
made=""
if command -v ffmpeg >/dev/null 2>&1; then
    if ffmpeg -hide_banner -loglevel error -y -f lavfi -i "testsrc=size=320x240:rate=15:duration=60" \
        -c:v libx264 -preset veryfast -profile:v baseline -pix_fmt yuv420p -g 15 -bf 0 -movflags +faststart \
        "$dir/ytclip-made.mp4" >/dev/null 2>&1 && [ -s "$dir/ytclip-made.mp4" ]; then
        made="$dir/ytclip-made.mp4"
        info=$(clip_info "$made")
        say "The clip made with ffmpeg: $info (seconds, pictures, pictures that begin a new one, its timeline, tracks and kinds, first picture, last picture, where an edit list starts it)"
        secs=""
        pics=""
        read -r secs pics begins <<<"$info" || true
        if [ "${secs:-0}" -ge 12 ] && [ "${pics:-0}" -ge 60 ]; then clip=$info; else made=""; fi
    else
        say "ffmpeg made no clip: the player gets the recording."
    fi
else
    say "The runner has no ffmpeg: the player gets the recording."
fi
annotate notice "install test: the clip of the test" "${made:+made with ffmpeg}${made:-recorded}: $clip (seconds, pictures, pictures that begin a new one, its timeline, tracks and kinds, first picture, last picture, where an edit list starts it)"
adb shell rm -f /sdcard/Movies/ytclip-test.mp4 >/dev/null 2>&1 || true
inserted=$(adb shell content insert --uri content://media/external/video/media \
    --bind relative_path:s:Movies/YtClip/ --bind _display_name:s:ytclip-test.mp4 \
    --bind mime_type:s:video/mp4 --bind owner_package_name:s:com.khaledmmg.ytclip 2>&1 | tr -d '\r' || true)
if [ -n "$made" ]; then
    adb push "$made" /sdcard/Movies/YtClip/ytclip-test.mp4 >/dev/null 2>&1 || true
else
    adb shell "cat $rec > /sdcard/Movies/YtClip/ytclip-test.mp4" >/dev/null 2>&1 || true
fi
adb shell content call --uri content://media/external --method scan_file \
    --arg /sdcard/Movies/YtClip/ytclip-test.mp4 >/dev/null 2>&1 || true
sleep 2
row=$(adb shell content query --uri content://media/external/video/media \
    --projection _display_name:owner_package_name:_size:duration 2>&1 | tr -d '\r' | grep "ytclip-test" | tail -n 1 || true)
say "The clip of the test in the media store: ${row:-none}"
case "$row" in
    *owner_package_name=com.khaledmmg.ytclip*) ;;
    *) fail "The media store has no clip of the test that belongs to YtClip." "insert: $inserted
query: $row" ;;
esac
case "$row" in
    *_size=0*) fail "The media store does not know the size of the clip of the test." "$row" ;;
esac
length=$(printf '%s' "$row" | sed -n 's/.*duration=\([0-9][0-9]*\).*/\1/p')
if [ "${length:-0}" -lt 12000 ]; then
    fail "The media store does not know the length of the clip of the test." "$row"
fi

echo "== The screens"
# Starting the app only shows the first tab. Since v13 step 2 the screens are built from what the Rust core
# answers, so the test opens the download sheet for a link and the three tabs, and fails when the app dies
# or an element is not there.
adb shell svc power stayon true >/dev/null 2>&1 || true
adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true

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

# Writes what is on the screen to $dir/ui.xml; returns 1 when that does not work. uiautomator ends
# as it began even when it has dumped nothing: it gives up when the screen does not come to rest
# for a second within ten ("ERROR: could not get idle state."), and the file on the device would
# then still be the one of an earlier dump. The file is therefore removed first, and the dump only
# counts when uiautomator says that it has written it.
dump_ui() {
    rm -f "$dir/ui.xml"
    adb shell rm -f /sdcard/ytclip-ui.xml >/dev/null 2>&1 || true
    adb shell uiautomator dump /sdcard/ytclip-ui.xml > "$dir/uiautomator.txt" 2>&1 || return 1
    grep -q "dumped to: /sdcard/ytclip-ui.xml" "$dir/uiautomator.txt" || return 1
    adb shell cat /sdcard/ytclip-ui.xml 2>/dev/null | tr -d '\r' > "$dir/ui.xml" || return 1
    [ -s "$dir/ui.xml" ]
}

# The text of the first view whose resource-id is $1, from the last dump; nothing when it is not there.
text_of() {
    python3 - "$dir/ui.xml" "$1" <<'PY' || true
import sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception:
    sys.exit(0)
for node in root.iter("node"):
    if node.get("resource-id", "") == sys.argv[2]:
        print(node.get("text", ""))
        break
PY
}

# The English text of the string $1, as tools/strings/strings.tsv holds it (the emulator is English).
en() {
    python3 - "$1" <<'PY'
import sys
for line in open("tools/strings/strings.tsv", encoding="utf-8"):
    if line.startswith(sys.argv[1] + "\t"):
        print(line.split("\t")[1])
        break
PY
}

# The middle of the first view whose attribute $2 (resource-id or text) is $1, as "x y"; nothing when
# the screen does not show it.
middle_of() {
    python3 - "$1" "$2" "$dir/ui.xml" "$SW" "$SH" <<'PY' || true
import re, sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[3]).getroot()
except Exception:
    sys.exit(0)
width, height = int(sys.argv[4]), int(sys.argv[5])
for node in root.iter("node"):
    if node.get(sys.argv[2]) == sys.argv[1]:
        found = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if found:
            x1, y1, x2, y2 = map(int, found.groups())
            x, y = (x1 + x2) // 2, (y1 + y2) // 2
            if 0 <= x < width and 0 <= y < height:
                print(x, y)
        break
PY
}

# Scrolls the screen by one swipe at its right edge, where no control sits: a swipe that starts on a text
# field would focus it and open the keyboard over the screen. $1 is "down" (what lies below comes into
# view) or "up".
scroll() {
    local from=$((SH * 65 / 100)) to=$((SH * 25 / 100))
    if [ "$1" = up ]; then from=$to; to=$((SH * 65 / 100)); fi
    adb shell input swipe $((SW - 6)) "$from" $((SW - 6)) "$to" 300
    sleep 1
}

# The height of the first view whose attribute $2 is $1, from the last dump; nothing when it is not
# there. The dump shows what is visible of a view, so a view that is cut off by the end of the screen
# (or of the list it lies in) is shorter here than it is.
height_of() {
    python3 - "$1" "$2" "$dir/ui.xml" <<'PY' || true
import re, sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[3]).getroot()
except Exception:
    sys.exit(0)
for node in root.iter("node"):
    if node.get(sys.argv[2]) == sys.argv[1]:
        found = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
        if found:
            x1, y1, x2, y2 = map(int, found.groups())
            print(y2 - y1)
        break
PY
}

# Taps the first view whose attribute $1 (resource-id or text) is $2; returns 1 when the screen does
# not show it. A view that is further down a list is brought into view by scrolling, at most $3 times,
# and when it is not found there the same number of scrolls the other way looks for it above: an
# earlier step may have scrolled past it.
tap_view() {
    local attr=$1 id=$2 swipes=${3:-0} try at tall down=0 up=0
    for try in $(seq 1 $((swipes * 2 + 4))); do
        if dump_ui; then
            at=$(middle_of "$id" "$attr")
            if [ -n "$at" ]; then
                # Only a strip of the view may be on the screen: bring more of it into view, so that the
                # tap lands on the view and what it opens can be seen.
                tall=$(height_of "$id" "$attr")
                if [ -n "$tall" ] && [ "$tall" -lt 40 ] && [ "$down" -lt "$swipes" ]; then
                    down=$((down + 1))
                    scroll down
                    continue
                fi
                # shellcheck disable=SC2086
                adb shell input tap $at
                return 0
            fi
        fi
        if [ "$down" -lt "$swipes" ]; then
            down=$((down + 1))
            scroll down
        elif [ "$up" -lt "$swipes" ]; then
            up=$((up + 1))
            scroll up
        elif [ "$try" -ge $((swipes * 2 + 3)) ]; then
            break
        else
            # a few more looks without scrolling: the view may still be on its way
            sleep 1
        fi
    done
    return 1
}

# What is on the screen, one line per view that has a name, a text or a description; $1 is how many
# lines at most (70 by default).
screen_dump() {
    if [ ! -s "$dir/ui.xml" ]; then
        echo "no dump: $(tr '\n' ' ' < "$dir/uiautomator.txt" 2>/dev/null || true)"
        return 0
    fi
    python3 - "$dir/ui.xml" "${1:-70}" <<'PY' || true
import sys
import xml.etree.ElementTree as ET
try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception as problem:
    print("unreadable dump:", problem)
    sys.exit(0)
most = int(sys.argv[2])
shown = 0
for node in root.iter("node"):
    name = node.get("resource-id", "").rsplit("/", 1)[-1]
    text = node.get("text", "")
    desc = node.get("content-desc", "")
    if not (name or text or desc):
        continue
    shown += 1
    if shown > most:
        print("...")
        break
    print("%s | %s | %s | %s" % (name, text[:40], desc[:30], node.get("bounds", "")))
PY
}

tap_id() { tap_view resource-id "$1" "${2:-0}"; }
tap_text() { tap_view text "$1" "${2:-0}"; }

# Taps the view $1, which has to be on the screen; $2 says what it is; $3 how often to scroll for it.
need() {
    if ! tap_id "$1" "${3:-0}"; then
        dump_ui || true
        fail "$2 is not on the screen." "$(screen_dump)"
    fi
}

# Fails when the view whose attribute $1 is $2 is not on the screen; $3 says what it is. It is not tapped.
# $4, when given, is a command whose output is put in front of what the screen shows in the message.
shown_view() {
    local attr=$1 id=$2 try
    for try in 1 2 3 4; do
        if dump_ui && [ -n "$(middle_of "$id" "$attr")" ]; then return 0; fi
        sleep 2
    done
    dump_ui || true
    fail "$3 is not on the screen." "$(${4:-true})$(screen_dump)"
}

# Fails when the view whose attribute $1 is $2 is on the screen; $3 says what it is. The screen has
# to be looked at for that: a dump that does not work is tried again, and one that never works
# fails the test, because what has not been seen is not gone.
absent_view() {
    local try
    for try in 1 2 3 4; do
        if dump_ui; then
            if [ -n "$(middle_of "$1" "$2")" ]; then
                fail "$3 is still on the screen." "$(screen_dump)"
            fi
            return 0
        fi
        sleep 2
    done
    fail "$3 could not be looked at." "uiautomator: $(tr '\n' ' ' < "$dir/uiautomator.txt" 2>/dev/null || true)"
}

shown() { shown_view resource-id "$1" "$2"; }
shown_text() { shown_view text "$1" "$2"; }
absent() { absent_view resource-id "$1" "$2"; }
absent_text() { absent_view text "$1" "$2"; }

# Prints "no" when the view whose resource-id is $1 is not below the view whose resource-id is $2,
# that is when the first one starts above the second one ends.
below() {
    python3 - "$dir/ui.xml" "$1" "$2" <<'PY' || true
import re, sys
import xml.etree.ElementTree as ET

def bounds(root, rid):
    for node in root.iter("node"):
        if node.get("resource-id") == rid:
            found = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
            if found:
                return tuple(map(int, found.groups()))
    return None

try:
    root = ET.parse(sys.argv[1]).getroot()
except Exception:
    sys.exit(0)
first, second = bounds(root, sys.argv[2]), bounds(root, sys.argv[3])
if first and second and first[1] < second[3]:
    print("no")
PY
}

# Taps the view whose attribute $1 is $2 until the view whose attribute $3 is $4 is on the screen ($5 is
# "shown") or no longer on it ($5 is "gone"); $6 says what went wrong, $7 how often to scroll for the view
# that is tapped. A tap can be lost while the app is busy, or land beside a control that has just moved,
# so the outcome is looked at and the tap repeated. A box of settings is only looked for, never tapped:
# a tap in its middle can land on a field inside it and open the keyboard over the sheet. The box can
# open below the fold of the screen, so it is looked for further down before the control is tapped again.
tap_until() {
    local attr=$1 id=$2 then_attr=$3 then_id=$4 want=$5 what=$6 swipes=${7:-0} try there looked
    for try in 1 2 3; do
        tap_view "$attr" "$id" "$swipes" || true
        sleep 1
        looked=0
        while :; do
            if dump_ui; then
                there=$(middle_of "$then_id" "$then_attr")
                if { [ "$want" = shown ] && [ -n "$there" ]; } || { [ "$want" = gone ] && [ -z "$there" ]; }; then
                    return 0
                fi
            fi
            if [ "$want" != shown ] || [ "$looked" -ge 2 ]; then break; fi
            scroll down
            looked=$((looked + 1))
        done
        # back to where the control was, for the next tap
        while [ "$looked" -gt 0 ]; do
            scroll up
            looked=$((looked - 1))
        done
    done
    dump_ui || true
    fail "$what" "$(screen_dump)"
}

ID=com.khaledmmg.ytclip:id

# A link opens the download sheet, the way a shared link does.
adb shell am start -W -n com.khaledmmg.ytclip/.MainActivity -a android.intent.action.VIEW \
    -d "https://www.youtube.com/watch?v=jNQXAC9IVRw" >/dev/null 2>&1 || true
sleep 6
shown "$ID/sheetClose" "The close button of the download sheet"
# What the sheet found out about the video: how long the player API and each yt-dlp read took, and
# what it says under the title. It is a notice, not a check (the site may refuse a runner), so a
# slow sheet can be seen without the log. It is taken while the sheet is still at the top, where
# the title stands, and when the reads are over (twenty seconds at most).
for look in $(seq 1 20); do
    if adb logcat -d -s YtClip:I 2>/dev/null | tr -d '\r' | grep -q "sheet: the complete read"; then break; fi
    sleep 1
done
sleep 1
dump_ui || true
annotate notice "install test: what the sheet read" "the sheet says: $(text_of "$ID/metaView")
$(adb logcat -d -s YtClip:I 2>/dev/null | tr -d '\r' | grep -E "meta:|sheet:" | tail -n 14 | cut -c1-220)"
tap_until resource-id "$ID/trimSwitch" resource-id "$ID/trimBox" shown \
    "The trim switch of the download sheet does not show its settings." 6
tap_until resource-id "$ID/subsSwitch" resource-id "$ID/subsBox" shown \
    "The subtitle switch of the download sheet does not show its settings." 3
alive "the download sheet"
# Back closes the sheet.
adb shell input keyevent KEYCODE_BACK
sleep 2
absent "$ID/sheetClose" "The download sheet"
step "The download sheet opens for a link, takes taps and closes."

need "$ID/nav_downloads" "The Downloads tab"
sleep 3
alive "the Downloads tab"

# The player, which the core puts over the screens: it opens for a file of the library, the picture
# goes on (the place it shows moves), the pause button stops it, the play button starts it again,
# the speed button and a tap on the picture do what they say, and Back closes it. A file that plays
# cannot be dumped (see below), so what the screen shows is read while the player is paused.

# What the player wrote to the log of the device: the last $1 lines that mention it (24 by default),
# without the time and the process the log puts in front of each. An annotation holds 4096 characters
# at most, so what is long is cut and what does not belong together is kept apart.
player_log() {
    adb logcat -d -s YtClip:I 2>/dev/null | tr -d '\r' | grep -i "player" | tail -n "${1:-24}" |
        sed -E 's/^[0-9-]+ [0-9:.]+ +[0-9]+ +[0-9]+ I YtClip +: //' | cut -c1-150
}

# What the app complained about, what the media service says about the player and what the media
# classes of the device wrote.
player_media() {
    echo "--- what the app complained about:"
    adb logcat -d -s YtClip:E 2>/dev/null | tr -d '\r' | tail -n 8 |
        sed -E 's/^[0-9-]+ [0-9:.]+ +[0-9]+ +[0-9]+ E YtClip +: //' | cut -c1-200
    echo "--- the media service:"
    adb shell dumpsys media.player 2>/dev/null | tr -d '\r' | grep -A 14 "pid(" | head -n 12 | cut -c1-180
    echo "--- the media classes:"
    adb logcat -d -t 3000 2>/dev/null | tr -d '\r' | grep -E "NuPlayer|MediaPlayer|MediaCodec|ACodec|CCodec|BufferQueue|SurfaceView" | tail -n 8 | cut -c1-180
}

# The three notices that tell why a step of the player failed.
player_report() {
    annotate notice "install test: what the player wrote" "$(player_log 60)"
    annotate notice "install test: what the media service says" "$(player_media)"
    annotate notice "install test: what the screen shows" "$(screen_dump)"
}

# Fails when the last dump of the screen did not work (it left no file behind); $1 says what was
# done last.
need_dump() {
    if [ ! -s "$dir/ui.xml" ]; then
        player_report
        fail "The player cannot be looked at $1." \
            "uiautomator: $(tr '\n' ' ' < "$dir/uiautomator.txt" 2>/dev/null || true)"
    fi
}

# How many lines the player has written to the log that begin with $1 ("player: $1").
player_lines() {
    adb logcat -d -s YtClip:I 2>/dev/null | tr -d '\r' | grep -c "player: $1" || true
}

# The place "m:ss" that the player shows, in seconds; -1 when it is not such a place.
seconds() {
    local m=${1%%:*} s=${1##*:}
    case "$m$s" in
        "" | *[!0-9]*) echo -1 ;;
        *) echo $((10#$m * 60 + 10#$s)) ;;
    esac
}

# The middle of the view whose resource-id is $1, as "x y", from what the activity itself reports
# (dumpsys activity top); nothing when the view is not there. This works at any time, also while
# the player plays: uiautomator then waits in vain for the screen to come to rest. The places that
# dumpsys writes are those of a view within its parent, so the places of the parents are added up.
live_middle() {
    adb shell "dumpsys activity top | sed -n '/View Hierarchy:/,\$p'" 2>/dev/null | tr -d '\r' |
        python3 -c '
import re, sys
name = sys.argv[1].rsplit("/", 1)[-1]
place = {}
for line in sys.stdin:
    text = line.lstrip(" ")
    depth = (len(line) - len(text)) // 2
    if "View Hierarchy:" in text:
        place = {}
        continue
    found = re.search(r"\{[0-9a-f]+ \S+ \S+ (-?\d+),(-?\d+)-(-?\d+),(-?\d+)\b", text)
    if not found:
        continue
    left, top, right, bottom = map(int, found.groups())
    up = (0, 0)
    for above in range(depth - 1, -1, -1):
        if above in place:
            up = place[above]
            break
    place[depth] = (up[0] + left, up[1] + top)
    if re.search(r"[:/]" + re.escape(name) + r"(\s|\})", text):
        print(up[0] + (left + right) // 2, up[1] + (top + bottom) // 2)
        break
' "$1"
}

need "$ID/tabDone" "The Downloaded tab of the Downloads tab"
sleep 2
shown_text "ytclip-test" "The clip of the test in the library"
# One tap on the row of the file opens the player. The row is found by the id of its title: the
# player shows the same title, and a second tap would land on the picture and hide the controls.
need "$ID/title" "The clip of the test in the library"
# The player says in its log when the file is ready, and it plays at once then. A file that plays
# cannot be dumped: the player moves the place it shows and its bar twice a second, and uiautomator
# gives up when the screen does not come to rest for a second within ten (it then says "ERROR:
# could not get idle state."). The app is therefore left alone long enough for the controls to
# auto-hide. A tap on the picture reveals them again; only then is the pause button tapped where
# the activity itself says that it is. Tapping the hidden button's old place would just toggle the
# picture and leave the file playing.
for look in $(seq 1 20); do
    if [ "$(player_lines "prepared")" -gt 0 ]; then break; fi
    sleep 1
done
sleep 5
adb shell input tap $((SW / 2)) $((SH / 2))
sleep 1
at=$(live_middle "$ID/playerPlay" || true)
if [ -z "$at" ]; then
    player_report
    fail "The player did not open for the file of the library." "the clip: $clip
$(screen_dump 14)"
fi
adb shell input tap $at
sleep 1
if ! dump_ui; then
    # the tap can be lost while it plays: it is tried again
    for try in 1 2; do
        adb shell input tap $at
        sleep 1
        if dump_ui; then break; fi
    done
fi
need_dump "after its pause button was tapped"
shown_view resource-id "$ID/player" "The player after a tap on a file of the library" player_log
shown_view resource-id "$ID/playerControls" "The controls of the player" player_log
# Where it is now that it has been paused. It has to be past the start: nothing was tapped that
# could have moved it there.
first=$(text_of "$ID/playerPos")
length=$(text_of "$ID/playerLen")
if [ "$(seconds "$first")" -lt 1 ]; then
    player_report
    fail "The player does not play the file." "the clip: $clip
the place it shows: '${first:-nothing}' of '${length:-?}'"
fi
# Paused: the place stays the same for two seconds.
sleep 2
dump_ui || true
need_dump "while it is paused"
second=$(text_of "$ID/playerPos")
if [ "$first" != "$second" ]; then
    player_report
    fail "The player goes on after its pause button was tapped." "the place it shows: '$first', then '${second:-nothing}'"
fi
# The same button starts it again. The player writes to the log where it is while it plays; a tap
# can be lost, so it is repeated until a new line of a playing player is there (three taps at most).
at=$(middle_of "$ID/playerPlay" resource-id)
if [ -z "$at" ]; then
    player_report
    fail "The play button of the player is not on the screen." "$(screen_dump 14)"
fi
playing=""
for try in 1 2 3; do
    lines=$(player_lines "at")
    adb shell input tap $at
    for look in 1 2 3 4; do
        sleep 1
        if [ "$(player_lines "at")" -gt "$lines" ]; then playing=1; break 2; fi
    done
done
if [ -z "$playing" ]; then
    player_report
    fail "The player does not play on after its play button was tapped." "the place it shows: '$first' when it was paused
$(player_log 12)"
fi
# And the same button stops it again. The tap can be lost while it plays, so it is repeated until
# the screen can be dumped; the place it shows has to be further than before.
sleep 1
for try in 1 2 3; do
    adb shell input tap $at
    sleep 1
    if dump_ui; then break; fi
done
need_dump "after it played on and was paused again"
third=$(text_of "$ID/playerPos")
if [ "$(seconds "$third")" -le "$(seconds "$first")" ]; then
    player_report
    fail "The player does not play on after its play button was tapped." \
        "the place it shows: '$first' when it was paused, '${third:-nothing}' after it played on"
fi
# The speed button: one tap makes it 1.25×. A tap can be lost, so it is looked at and repeated.
speed=""
for try in 1 2 3; do
    need "$ID/playerSpeed" "The speed button of the player"
    sleep 1
    if dump_ui && [ -n "$(middle_of "1.25×" text)" ]; then speed=1; break; fi
done
if [ -z "$speed" ]; then
    player_report
    fail "The speed button of the player does not show 1.25×." "$(screen_dump 14)"
fi
# The speed was changed while the file is paused: it stays where it is.
fourth=$(text_of "$ID/playerPos")
if [ "$fourth" != "$third" ]; then
    player_report
    fail "The player went on when its speed was changed while it is paused." "the place it shows: '$third' before, '${fourth:-nothing}' after"
fi
tap_until resource-id "$ID/video" resource-id "$ID/playerControls" gone \
    "A tap on the picture does not hide the controls of the player."
tap_until resource-id "$ID/video" resource-id "$ID/playerControls" shown \
    "A tap on the picture does not show the controls of the player again."
alive "the player"
adb shell input keyevent KEYCODE_BACK
sleep 2
absent "$ID/player" "The player"
step "The player opens for a file of the library, plays it, pauses and closes."

# What the device says when a tab did not open: the window that has the focus, and the views the
# activity has at the end of its tree (one that lies over the bar stands here, with its flags).
device_says() {
    echo "--- the window with the focus:"
    adb shell dumpsys window 2>/dev/null | tr -d '\r' | grep -E "mCurrentFocus|mFocusedApp" | head -n 4 | cut -c1-220
    echo "--- the last views of the activity (dumpsys activity top):"
    adb shell "dumpsys activity top | sed -n '/View Hierarchy:/,\$p'" 2>/dev/null | tr -d '\r' | tail -n 34 | cut -c1-150
}

# The Settings tab is drawn from what the core answers: its rows are there, a row opens its dialog,
# and the search box hides the rows whose title does not contain what is typed. The first tap must
# open it: repeating a lost tap here would hide a navigation regression instead of catching it.
need "$ID/nav_settings" "The Settings tab"
sleep 2
if ! dump_ui || [ -z "$(middle_of "$ID/settingsSearch" resource-id)" ]; then
    annotate notice "install test: what the device says" "$(device_says)"
    fail "The first tap on the Settings tab did not open its search box." \
        "--- what the app wrote:
$(adb logcat -d -s YtClip:I YtClip:E 2>/dev/null | tr -d '\r' | tail -n 12 | cut -c1-200)
--- the screen:
$(screen_dump 50)"
fi
# The pane the core describes takes the place of the old one, above the bar.
if dump_ui && [ "$(below "$ID/nav" "$ID/settingsPane")" = "no" ]; then
    fail "The bar is not below the Settings tab." "$(screen_dump)"
fi
tap_until text "$(en theme)" resource-id "$ID/theme_anim" shown \
    "The Theme row of the Settings tab does not open its dialog."
tap_until text "$(en done)" resource-id "$ID/theme_anim" gone \
    "The Done button of the theme picker does not close it."
need "$ID/settingsSearch" "The search box of the Settings tab"
adb shell input text trim
sleep 2
shown_text "$(en precise_trimming_by_default)" "The row the search box keeps"
absent_text "$(en theme)" "A row the search box hides"
alive "the Settings tab"
step "The Settings tab opens, shows what the core sends, opens a dialog and filters its rows."

# Back closes the keyboard, or goes back to the first tab when no keyboard is open.
adb shell input keyevent KEYCODE_BACK
sleep 2
need "$ID/nav_browse" "The Browse tab"
sleep 2
alive "the Browse tab"
step "The three tabs open."
say "**$tag is installed, the core answers, and the screens open.**"
