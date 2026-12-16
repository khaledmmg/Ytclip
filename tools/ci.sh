#!/usr/bin/env bash
#
# Everything CI runs, in one command, cheapest failure first.
#
#   tools/ci.sh                 the checks, a debug APK and the shrunk release APK
#   tools/ci.sh --release       the checks and a signed, shrunk release APK (build/dist/)
#   tools/ci.sh --release --publish [--prerelease]
#                               ... and a GitHub release v<versionName> (needs gh)
#
# What it needs: JDK 17, the Android SDK (compile SDK 36 with build-tools, ANDROID_HOME set), Rust with the
# aarch64-linux-android target, cargo-ndk (cargo install cargo-ndk --locked) and an NDK (ANDROID_NDK_HOME).
#
# Environment:
#   YTCLIP_ABIS              ABIs to build, arm64-v8a by default (arm64-v8a,x86_64 for an emulator)
#   YTCLIP_KEYSTORE_FILE     the release signing key; with YTCLIP_KEYSTORE_BASE64 it is written to a temp file
#   YTCLIP_KEYSTORE_BASE64   base64 of the key (repository secret)
#   YTCLIP_KEYSTORE_PASSWORD, YTCLIP_KEY_ALIAS, YTCLIP_KEY_PASSWORD   the key's secrets
#
# The Rust engine is built twice: for this machine, so that EngineParityTest compares its answers with the
# Kotlin reference and the crate's own tests can run, and for the phone (app/src/main/jniLibs), so that the
# APK carries it.

set -euo pipefail
cd "$(dirname "$0")/.."

release=false
publish=false
prerelease=false
for arg in "$@"; do
    case "$arg" in
        --release) release=true ;;
        --publish) publish=true; release=true ;;
        --prerelease) prerelease=true ;;
        -h|--help) sed -n '2,/^$/p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) die "unknown option '$arg' (try --help)" ;;
    esac
done

logs=build/ci
dist=build/dist
mkdir -p "$logs"
: > "$logs/steps.log"

step() {
    printf '\n== %s\n' "$*"
    echo "$*" >> "$logs/steps.log"
}

note() { # a message for the run page in CI, plain text elsewhere
    if [ "${GITHUB_ACTIONS:-}" = true ]; then echo "::$1::$2"; else echo "$2"; fi
}

# Stops with a reason of its own. The reason is kept, so that it shows on the run page in CI as well.
die() {
    echo "tools/ci.sh: $*" >&2
    printf '%s\n' "$*" > "$logs/reason.txt"
    exit 1
}

on_exit() {
    local status=$?
    if [ "$status" -ne 0 ]; then
        echo "tools/ci.sh: failed in step: $(tail -n 1 "$logs/steps.log")" >&2
        if [ "${GITHUB_ACTIONS:-}" = true ]; then
            python3 tools/ci_failure_notes.py "$logs/reason.txt" "$logs"/*.log "$logs/apk-report.md" || true
        fi
    fi
}
trap on_exit EXIT

abis=${YTCLIP_ABIS:-arm64-v8a}
gradle_args=(-Pytclip.abis="$abis" --stacktrace)

# Gradle, with the output in a log file. When the network refused a download (Maven Central answers
# "429 Too Many Requests" to addresses shared by many runners) the same command is tried again,
# at most twice; any other failure is final.
gradle() { # gradle <log file> <task...>
    local log=$1
    shift
    local attempt=1
    while true; do
        if ./gradlew "$@" 2>&1 | tee "$log"; then
            return 0
        fi
        if [ "$attempt" -ge 3 ] || ! grep -q -E "Too Many Requests|Could not (GET|HEAD)|Connection reset|Premature end of Content-Length|Read timed out" "$log"; then
            return 1
        fi
        attempt=$((attempt + 1))
        echo "tools/ci.sh: the network refused a download, trying again (attempt $attempt of 3)" >&2
        sleep $((attempt * 20))
    done
}

step "String resources are up to date"
python3 tools/gen_strings.py --check 2>&1 | tee "$logs/strings.log"

step "Resources the screens name are up to date"
python3 tools/gen_res.py --check 2>&1 | tee "$logs/res.log"

step "Rust engine for this machine"
cargo build --release --manifest-path rust/ytclip-engine/Cargo.toml 2>&1 | tee "$logs/cargo-host.log"
host_lib=rust/ytclip-engine/target/release/libytclip_engine.so
if [ ! -f "$host_lib" ]; then
    host_lib=rust/ytclip-engine/target/release/libytclip_engine.dylib
fi
if [ ! -f "$host_lib" ]; then
    die "the Rust engine for this machine was not built, so EngineParityTest would be skipped"
fi

step "Rust unit tests (the engine and the app logic in core/)"
cargo test --release --manifest-path rust/ytclip-engine/Cargo.toml 2>&1 | tee "$logs/cargo-test.log"

step "Rust engine for the phone ($abis)"
if ! cargo ndk --version >/dev/null 2>&1; then
    die "cargo-ndk is missing: cargo install cargo-ndk --locked"
fi
# 16 KB pages: phones with Android 15 or newer may run arm64 code on 16 KB pages, which a library linked
# for 4 KB pages cannot be loaded on.
page="-C link-arg=-Wl,-z,max-page-size=16384"
ndk_targets=()
for abi in ${abis//,/ }; do
    ndk_targets+=(-t "$abi")
    case "$abi" in
        arm64-v8a) export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="$page" ;;
        armeabi-v7a) export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_RUSTFLAGS="$page" ;;
        x86_64) export CARGO_TARGET_X86_64_LINUX_ANDROID_RUSTFLAGS="$page" ;;
        *) die "unknown ABI '$abi' (arm64-v8a, armeabi-v7a or x86_64)" ;;
    esac
done
# cargo-ndk reads the manifest from the directory it is started in, so it runs inside the crate.
root=$PWD
(cd rust/ytclip-engine && cargo ndk ${ndk_targets[@]+"${ndk_targets[@]}"} \
    -o "$root/app/src/main/jniLibs" build --release) 2>&1 | tee "$logs/cargo-android.log"

step "Unit tests (the Kotlin reference and the Rust engine)"
gradle "$logs/tests.log" testDebugUnitTest "${gradle_args[@]}"
python3 tools/check_test_results.py app/build/test-results/testDebugUnitTest \
    --require com.khaledmmg.ytclip.engine.EngineParityTest 2>&1 | tee -a "$logs/tests.log"

step "Android lint"
if ! gradle "$logs/lint.log" lintDebug "${gradle_args[@]}"; then
    echo "== Lint report"
    cat app/build/intermediates/lint_intermediate_text_report/debug/lintReportDebug/lint-results-debug.txt | tee -a "$logs/lint.log"
    exit 1
fi

if [ "$release" != true ]; then
    step "Debug APK"
    gradle "$logs/assemble-debug.log" assembleDebug "${gradle_args[@]}"
    step "Verify the debug APK"
    # a failed check has to fail the run, not only show up in the report
    python3 tools/verify_apk.py app/build/outputs/apk/debug/app-debug.apk --gradle-file app/build.gradle.kts --require-tools \
        2> "$logs/verify-debug.log" | tee "$logs/apk-report-debug.md"
fi

# The release APK is the one that is published, and the only one R8 shrinks: a class it removes or renames
# breaks the app although the debug build works. So it is built and checked in every run.
if [ "$release" = true ]; then
    if [ -n "${YTCLIP_KEYSTORE_BASE64:-}" ]; then
        YTCLIP_KEYSTORE_FILE=$(mktemp)
        printf '%s' "$YTCLIP_KEYSTORE_BASE64" | base64 -d > "$YTCLIP_KEYSTORE_FILE"
        chmod 600 "$YTCLIP_KEYSTORE_FILE"
        export YTCLIP_KEYSTORE_FILE
        note notice "The APK is signed with the key from the repository secrets."
    elif [ -z "${YTCLIP_KEYSTORE_FILE:-}" ]; then
        note warning "No signing key configured: the APK is signed with the public development key from the repository (keystore/ytclip-dev.p12). Add the YTCLIP_KEYSTORE_BASE64 secret to sign with your own key."
    fi
fi
step "Release APK (shrunk with R8)"
gradle "$logs/assemble.log" assembleRelease "${gradle_args[@]}"
apk=app/build/outputs/apk/release/app-release.apk

step "Verify the release APK"
python3 tools/verify_apk.py "$apk" --gradle-file app/build.gradle.kts --require-tools --require-signature \
    2> "$logs/verify.log" | tee "$logs/apk-report.md"

if [ "$release" = true ]; then
    version=$(sed -n 's/.*versionName *= *"\([^"]*\)".*/\1/p' app/build.gradle.kts | head -n 1)
    mkdir -p "$dist"
    cp "$apk" "$dist/ytclip-$version.apk"
    cp "$logs/apk-report.md" "$dist/apk-report.md"
    (cd "$dist" && sha256sum "ytclip-$version.apk" > sha256sums.txt && cat sha256sums.txt)

    if [ "$publish" = true ]; then
        step "Publish GitHub release v$version"
        if gh release view "v$version" >/dev/null 2>&1; then
            die "release v$version already exists. Bump versionName in app/build.gradle.kts first."
        fi
        # The notes say what a user needs when an install fails: the size and the SHA-256 of the file, and
        # what to do when the phone calls the package invalid. A download that was damaged on the way keeps
        # its size, so the size alone proves nothing.
        sha=$(cut -d' ' -f1 "$dist/sha256sums.txt")
        size=$(wc -c < "$dist/ytclip-$version.apk" | tr -d ' ')
        notes="YtClip v$version

Install the attached APK (\`ytclip-$version.apk\`) on an arm64-v8a device running Android 10 or newer.
See THIRD_PARTY_NOTICES.md for the licences of the bundled components.

## Check the download

The file is $size bytes and its SHA-256 is

\`$sha\`

The same value is in \`sha256sums.txt\` (\`sha256sum -c sha256sums.txt\` on a computer). A phone shows the right size even for a file whose contents were damaged on the way, so compare the checksum when an install fails.

## \"The package appears to be invalid\" although the size is right

The file was most likely damaged on its way to the phone.

1. Delete it.
2. Switch off a VPN or a download accelerator.
3. Download it again with another browser, or on mobile data instead of Wi-Fi.
4. Compare the checksum before installing.

If it still fails, remove the installed older YtClip and try once more."
        if [ "$prerelease" = true ]; then
            gh release create "v$version" "$dist/ytclip-$version.apk" "$dist/sha256sums.txt" "$dist/apk-report.md" \
                --title "YtClip v$version" --notes "$notes" --prerelease
        else
            gh release create "v$version" "$dist/ytclip-$version.apk" "$dist/sha256sums.txt" "$dist/apk-report.md" \
                --title "YtClip v$version" --notes "$notes"
        fi
    fi
fi

step "Done"
echo "tools/ci.sh: every check passed"
