# Capability Map: YtClip Engineering & Product Improvements

Status: proposed

This map decomposes the proposed YtClip improvements into independently testable modules with clear dependency direction. We will work through them one by one using the gated spec-driven workflow (`SPECIFY → PLAN + TASKS → IMPLEMENT`).

| Module id | Responsibility | Depends on |
|---|---|---|
| `ci-build-consistency` | Align Gradle version across `ci.yml` (`9.9.3` → `9.9.4`) and `README.md`, enable Gradle and Cargo/cargo-ndk caching in CI, avoid redundant rebuilds in the `release` job, and evaluate/update `targetSdk = 36`. | — |
| `main-activity-state` | Extract download-sheet, browser, and thumbnail mutable fields out of `MainActivity.kt` into a dedicated `ViewModel`/state holder so state survives configuration changes cleanly. | — |
| `renderer-decomposition` | Split `Renderer.kt` (~1,373 lines) into focused files (widget builders, dialog handling, effect execution) with no behavior change. | — |
| `rust-module-splits` | Split oversized Rust files (`screen/settings.rs`, `screen/downloads.rs`, `core/flow.rs`) into cohesive submodules with no behavior change. | — |
| `screen-snapshot-tests` | Add Rust snapshot/golden tests for UI trees emitted by `settings.rs`, `downloads.rs`, and `player.rs`, verifying all referenced ids/strings match `Res.kt`. | — |
| `renderer-reconciliation-tests` | Add Robolectric or instrumented tests verifying `Renderer` tree diffing preserves scroll position, focus, and typed text across updates. | `renderer-decomposition` |
| `download-sheet-rust-ui` | Migrate `DownloadSheet.kt` (~844 lines) to the Rust-described UI tree rendered by `Renderer.kt`. | `main-activity-state`, `renderer-decomposition` |
| `player-background-pip` | Support background audio playback with a `MediaSession` notification and Picture-in-Picture (PiP) for downloaded videos in `PlayerView.kt`. | — |
| `storage-dashboard` | Add a storage breakdown (videos, audio, subtitles, temp files, yt-dlp cache) with one-tap cleanup in Settings/Library. | — |
| `preset-sharing` | Allow exporting and importing individual download presets as JSON or short codes. | — |
| `playlist-auto-watch` | Add optional local-only periodic `WorkManager` check for new videos in followed playlists/channels. | — |

## Build Order

1. **`ci-build-consistency`** (lowest risk, immediate value — fixes version drift and speeds up every subsequent CI run)
2. `main-activity-state` → `renderer-decomposition` → `renderer-reconciliation-tests`
3. `rust-module-splits` and `screen-snapshot-tests` (independent of Kotlin UI refactors)
4. `download-sheet-rust-ui` (after `main-activity-state` and `renderer-decomposition`)
5. Product features in any order: `player-background-pip`, `storage-dashboard`, `preset-sharing`, `playlist-auto-watch`

## Notes on Already-Existing Coverage

- `tools/ci.sh` already runs `python3 tools/gen_strings.py --check`, `python3 tools/gen_res.py --check`, and `cargo test --release --manifest-path rust/ytclip-engine/Cargo.toml`. So `screen-snapshot-tests` should focus specifically on UI-tree JSON golden/snapshot assertions rather than duplicating string/resource checks.
