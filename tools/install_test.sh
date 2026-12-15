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
