# Contributing

## Build and check

Everything CI runs is one command, started from the root of the repository:

```sh
tools/ci.sh              # the checks, a debug APK and the shrunk release APK
tools/ci.sh --release    # the same, and a signed release APK in build/dist/
```

It needs JDK 17, the Android SDK (compile SDK 36 with build-tools), Rust with the
`aarch64-linux-android` target, cargo-ndk and an NDK (`ANDROID_NDK_HOME`). `tools/ci.sh --help`
lists the environment variables. `.github/workflows/ci.yml` runs the same command on every push and
pull request.

## Where things are

| Path | What |
| --- | --- |
| `app/src/main/java/com/khaledmmg/ytclip/` | the app |
| `app/src/engine/kotlin/com/khaledmmg/ytclip/engine/` | `Engine` (Rust through JNI, Kotlin fallback) and `ref/Ref.kt`, the reference |
| `app/src/test/java/com/khaledmmg/ytclip/engine/` | `EngineParityTest` and its cases |
| `rust/ytclip-engine/` | the Rust port and its JNI bridge; see its README |
| `tools/` | the command above and its helpers |
| `tools/strings/` | the translated strings; `python3 tools/gen_strings.py` writes the `values-*` folders |

## Changing an engine function

`Ref.kt` is the reference the app falls back to, and `rust/ytclip-engine/src/port.rs` has to answer
the same. Change both, add cases to `EngineCases.kt`, and run `tools/ci.sh`: the parity test fails
on any difference between the two.

## Pull requests

Open pull requests from a branch into `main`. A change to a dependency, a command or a step also
updates the READMEs and `THIRD_PARTY_NOTICES.md`. Keep secrets, keys and build outputs out of the
commits; `app/src/main/jniLibs/` and `rust/ytclip-engine/target/` are ignored for that reason.
