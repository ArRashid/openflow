# Changelog

All notable changes to OpenFlow are documented here. The format is based on Keep a Changelog.

## [0.1.1] — 2027-01-01

### Changed
- New look for the app, keyboard and floating bubble, with light and dark colours (system colours on Android 12+).
- Settings, language packs and other screens are grouped into cards; setup shows progress and collapses when done.
- The shared styling lives in a new `:ui` module; no new third-party libraries.

### Fixed
- The floating bubble could stay invisible and flicker the keyboard, because its window took input focus.
- The bubble now starts below the status bar and follows the finger when dragged.
- Cancelling the bubble consent no longer leaves "Arm the bubble" switched on.

## [0.1.0] — 2027-01-01 (first public release)

### Changed
- App ID is now `io.github.arrashid.openflow`; remove any earlier debug or test build.

### Fixed
- The floating bubble lacked the `FOREGROUND_SERVICE` permission.

## [Earlier unreleased notes]

### Added
- Bengali voice pack; language packs are listed one language at a time.
- Download a voice file from a pasted https address.

## [0.0.0] — 2026-12-31 (Phase 0.1 scaffold)

### Added
- Gradle 9.9.4 wrapper + version catalogue (`gradle/libs.versions.toml`): AGP 9.5.3, Kotlin 2.5.0, JUnit 6.1.3. All versions pinned; no dynamic versions.
- Module graph per ARCHITECTURE.md (RULES.md):
  - `:dictation` (anchor; no project dependencies — enforced by unit test)
  - `:text` (pure JVM Kotlin; no `android.*` imports — enforced by unit test)
  - `:asr`, `:data`, `:llm`, `:ime`, `:bubble` (Android library; all wire `api()`/`implementation` of `:dictation`)
  - `:app` — empty launcher Activity showing "OpenFlow". No Compose yet.
- `.gitignore`, `LICENSE` (Apache-2.0), `NOTICE`, `.github/workflows/ci.yml` (lint + test + build).
- Dependency-check unit tests: `:dictation` for "no project dependencies", `:text` for "no android imports".

### Changed
- None yet.
- Phase 0.2 (TinyASR build, models, JNI) is blocked on model downloads and a real phone.

## [0.2] — 2026-12-31 (Phase 0.2 — agent layers)

### Added
- Vendored TinyASR snapshot at pinned commit `c2e03f26442ab2e4b9e14c3919a85eede2f86d84` (N1 vendored fallback; RULES N2 — byte-exact copy, no local patches) under `third_party/tinyasr/`, with `README.md` and `VERIFY.md` documenting verification.
- `models/catalog.json` — pinned model revision `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239`; `en-ru-uk` en-ru-uk pack + `silero_vad.onnx`, with SHA-256 pinned to the `.gz` sources (payloads gitignored, never committed).
- `:asr` module: `TinyAsrEngine` companion (version check N4 at construction, typed exceptions N6), `TinyAsrSession` (one language per session N6, auto-close N9), `TinyAsrNative` (`extern "C"` JNI bridge, UTF-8 strings N8), `TinyAsrParser` (commit/partial/replace/eou + Hindi/emoji, 15 unit tests).
- CMake + cargo-ndk static lib `libtinyasr.a` for arm64-v8a and x86_64, linked via `:asr` externalNativeBuild; `libopenflow_asr.so` exports all 13 bridge symbols with plain JNI names (extern "C" fix).
- Debug driver `TinyAsrCheckActivity` — version (N4) → real load → wrong-language rejection → session create → push → finish → lang → close → engine close → corrupt/missing/unknown-language rejection.
- `NOTICE` credits TinyASR (Apache-2.0) and Silero VAD (MIT).
- CI: NDK r28+ + cargo-ndk build + `zipalign -c -P 16 -v 4` 16 KB alignment check (N11).

### Fixed
- JNI bridge functions in `openflow_asr.cpp` were compiled without `extern "C"`, producing mangled export names and an `UnsatisfiedLinkError` on install. Wrapped the bridge in `extern "C"`.

### Changed
- Rust vendored snapshot now carries `third_party/tinyasr/.gitignore` (excludes `target/`, `Cargo.lock`); build artifacts are not committed.

### Not done (needs human)
- WAV-transcript exit, 50× load/free, and known-clip WER — real phone required. Emulator structural checks are green but do not stand in for the Phase 0 exit.

## [0.3] — 2026-12-31 (Phase 0.3 agent layers)

### Added
- `models/catalog.json` now pins `hi-mr-ur` (Hindi/Marathi/Urdu) alongside `en-ru-uk`: `hi-mr-ur.tzf.gz`, 31.8 MiB, SHA-256 `e3e9...a94ed` (downloaded at the pinned revision to hash it; payload gitignored).
- Pure-Kotlin WER normalizer + calculator for the accuracy gate (`asr/src/main/kotlin/com/openflow/asr/Wer.kt`): NFKC fold, Devanagari/Arabic-Indic/extended-Arabic-Indic digit fold to ASCII, ROOT lowercase, tokenisation on any non-letter/non-digit/non-mark boundary (keeps Hindi conjuncts and vowel signs inside tokens), leading-zero strip of digit tokens. `Wer` is a Levenshtein count over token lists — substitutions/deletions/insertions with WER = errors/reference words, uncapped, 0.0 when both sides are empty and 1.0 for an empty reference with words. 17 JUnit tests synthetic-data-only (`WerTest`), 17/17 green; `lint` green.
- No audio, real transcripts or field contents in tests (P2); the 0.3 gate report contains none of these either.

### Not done (needs human)
- `docs/reports/asr-baseline.md`: WER, stop-to-final time and memory on a real phone. Needs 50 consented clips per group with correct transcripts from the people it measures, the `hi-mr-ur` pack is pinned and its `.gz` hashed at this revision, but the 50 consented clips with correct transcripts and the real-phone report remain with the human. No report is made on this checkout.

## [Unreleased]

### Added
- Voice keyboard with live preview, undo, use raw text, held text and password blocking.
- Four-step setup, settings, language pack screen with file import, licences screen.
- Offline cleanup (spoken commands, fillers), personal dictionary, snippets, optional history.
- Opt-in AI polish with consent per address, Keystore-encrypted key and offline fallback.

### Fixed
- Words committed while audio was still streaming were dropped from the transcript.
- Stopping a long dictation could lose buffered audio; capture could block on inference.
- The storage check always reported 1 GB free.
- The release manifest declared a debug-only activity.
- Silero VAD copyright line in `NOTICE` now matches the upstream licence.

<!-- Maintained by maintainers on the same PR that touches the artifact they change. -->
