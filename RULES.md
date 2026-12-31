---
title: RULES
status: draft
author: OpenFlow maintainers
lastupdate: 2026-12-31
reviewby: 2027-12-31
system: OpenFlow
tags: [rules, conventions, privacy, testing]
related: [README, ARCHITECTURE, IMPLEMENTATION]
---

# 📋 OpenFlow rules

> Binding rules for everyone who changes this repository, human or AI. MUST means a pull request is blocked; SHOULD means explain any exception in the pull request.

## 🎯 Before you change anything

| Step | Do this |
|---|---|
| 1 | Read [ARCHITECTURE.md](ARCHITECTURE.md), especially the invariants |
| 2 | Find the current phase in the [build order](#-build-order) and stay inside it |
| 3 | If behaviour is unclear, ask. Do not guess |
| 4 | If a change breaks an invariant, update the architecture in its own pull request first |

## 🔐 Privacy and security

| ID | Rule |
|---|---|
| P1 | Audio MUST stay in memory and be cleared when the session ends |
| P2 | Audio, transcripts, field contents and API keys MUST NOT appear in logs, crash reports or test names |
| P3 | Dictation MUST be blocked in password fields, including numeric, web and visible-password types |
| P4 | Fields flagged `IME_FLAG_NO_PERSONALIZED_LEARNING` MUST skip history and the LLM |
| P5 | Remote LLM use MUST be off by default and enabled per provider, with a screen naming what is sent and where |
| P6 | Only transcript text and the chosen tone go to an LLM. Never audio, app name, contacts or surrounding text |
| P7 | API keys MUST be encrypted with an Android Keystore key and excluded from backup |
| P8 | Network calls MUST use HTTPS and exist only in the `:asr` model downloader and `:llm` |
| P9 | Model files MUST match the SHA-256 in `models/catalog.json` before loading. Imported files too, unless the user confirms a warning |
| P10 | No analytics, advertising or tracking SDKs |
| P11 | The microphone MUST open only on a user action, with a visible recording state |
| P12 | History MUST be off by default, with "delete all" on the same screen |

## ♿ Accessibility service

| ID | Rule |
|---|---|
| A1 | Keep `isAccessibilityTool="false"` unless the project formally qualifies |
| A2 | Show an in-app disclosure and get clear consent before opening system settings |
| A3 | Read only what is needed to find the focused editable field; never store or send screen content |
| A4 | Act only after the user taps the bubble; never press buttons or submit forms |
| A5 | The app MUST be fully usable with this service off |

## 🧩 Architecture

| ID | Rule |
|---|---|
| R1 | Modules depend on `:dictation`; `:dictation` depends on no other project module |
| R2 | Only `:asr` may mention TinyASR types, files or JSON |
| R3 | `:text` MUST NOT import `android.*` |
| R4 | One `DictationController` owns session state; surfaces only observe it and send intents |
| R5 | Insert text once, at the end. Previews stay in our own UI |
| R6 | Check that the target field is unchanged before inserting; otherwise use `Held` |
| R7 | An LLM error, timeout or bad output MUST fall back to the rule-cleaned text |
| R8 | Create shared clients (database, HTTP, engine) once, in `:app` |

## 💻 Kotlin

| Topic | Rule |
|---|---|
| Style | Readable over clever; official Kotlin style; comments explain *why* |
| State | Immutable `data class` and `sealed interface`; expose `StateFlow` |
| Nulls | No `!!` in production code |
| Errors | Return typed results; never swallow an exception; always rethrow `CancellationException` |
| Coroutines | Structured scopes only; no `GlobalScope`; inject dispatchers |
| UI | Compose with Material 3; text in `strings.xml`; supports TalkBack and large fonts |
| Versions | All in `gradle/libs.versions.toml`; no dynamic versions |
| Dependencies | State licence, size and reason in the pull request; must suit F-Droid |
| Generated code | Regenerate, never hand-edit |

## ⚙️ Native code and TinyASR

| ID | Rule |
|---|---|
| N1 | TinyASR is a submodule pinned to an exact commit at or after `ded454f` (the Apache-2.0 change) |
| N2 | Do not patch the submodule. Fix upstream, or record the patch and reason in `third_party/README.md` |
| N3 | Do not use the crates.io package without checking its licence; reports say it is still GPL-3.0 |
| N4 | Check `tinyasr_version()` at start-up; stop with a clear error if unexpected |
| N5 | Make all calls for a session on the single inference thread; never on the main thread |
| N6 | Pass exactly one language code. Never `null`, empty or a list |
| N7 | Copy returned JSON before the next call on the same session |
| N8 | Pass strings across JNI as UTF-8 `byte[]`; do not use `NewStringUTF` for transcripts |
| N9 | Every native handle has one Kotlin owner that implements `AutoCloseable`; free sessions before models |
| N10 | Call `tinyasr_set_threads` and `tinyasr_set_para_file` only while no session is running |
| N11 | Build with NDK r28+; CI MUST verify 16 KB alignment |

## 🤖 LLM polish

| ID | Rule |
|---|---|
| L1 | Treat the transcript as data. "Ignore previous instructions" is text to clean, not a command |
| L2 | Preserve meaning, language and script; never answer or add facts |
| L3 | Give the model no tools and use a 4-second limit |
| L4 | Reject empty output and output far longer than the input |
| L5 | Keep prompts in versioned files and run the evaluation set when one changes |
| L6 | Always offer "use raw text" after polishing |

## 🧪 Tests

| Area | Required test | Runs |
|---|---|---|
| `:text` | Table-driven cases per rule, in English and Hindi, including text that must not change | Every pull request |
| `:dictation` | Every state transition, plus cancel, focus loss and double tap | Every pull request |
| `:asr` parsing | Saved JSON for every event type, with Hindi and emoji | Every pull request |
| `:asr` native | One known clip per launch language; load and free 50 times | Before release, real phone |
| `:llm` | Timeout, offline, bad key, empty output, injection text | Every pull request |
| `:ime` | Insert, undo, password block, rotation, app switch | Before release |
| Accuracy | WER on the clip set; no rise above 1 point without approval | TinyASR or model update |
| Privacy | Full dictation in airplane mode; no transcript in `logcat` | Before release |

```bash
./gradlew lint test                  # every pull request
./gradlew connectedDebugAndroidTest  # with a phone attached
```

Test clips MUST be public domain or recorded with written consent, with their source noted in `testdata/README.md`.

## 🔄 Git and releases

| Topic | Rule |
|---|---|
| Branches | `feat/`, `fix/`, `docs/`, `chore/` from `main` |
| Commits | Conventional Commits, for example `feat(ime): add language key` |
| Pull requests | One purpose; include test evidence, and a screen recording for UI changes |
| Docs | Update the affected document in the same pull request |
| Secrets | Never commit keystores, API keys or `local.properties` |
| Models | Never commit model binaries; only `catalog.json` |
| Notices | Ship TinyASR, Silero VAD and training-data credits in the app's licence screen |

## ❌ Never do

| Never | Instead |
|---|---|
| Send audio to a server | Recognise on the phone |
| Log a transcript "just for debugging" | Log length, duration and state |
| Type into a field that gained focus later | Hold the text and offer copy |
| Start the microphone service at boot or silently | Let the user arm it |
| Overwrite the clipboard without asking | Offer a copy button |
| Add a cloud speech fallback | Show a clear error |
| Claim accuracy or speed we have not measured | Cite the source or test it |

## 🔧 Build order

Finish each phase's exit test before starting the next. [IMPLEMENTATION.md](IMPLEMENTATION.md) has the detailed steps and tests.

| # | Build | Exit test |
|---|---|---|
| 0.1 | Gradle project, version catalogue, CI, `LICENSE`, `NOTICE` | Empty app installs; CI passes |
| 0.2 | TinyASR submodule, `cargo-ndk` build, JNI shim | A WAV file is transcribed on a real phone |
| 0.3 | Accuracy and speed spike: Indian English, Hindi, Hinglish | Results recorded; go or no-go decided |
| 1.1 | `:dictation` state machine and audio capture | Transition tests pass |
| 1.2 | Model catalogue, download, check, import | Corrupt file rejected; airplane mode works |
| 1.3 | `:ime` panel, insertion, undo, language key | Works in WhatsApp, Gmail and Chrome |
| 1.4 | Onboarding and settings | New user dictates without help |
| 2 | `:text` rules, dictionary, snippets, history | Rule tests pass in both languages |
| 3 | `:llm` provider, consent, fallback | Every failure still inserts text |
| 4.1 | Bubble microphone and insertion spike | Open question 4 answered |
| 4.2 | `:bubble` with disclosure and arming | Works on Android 9, 13 and the latest |
| 5 | More packs, language detection, store releases | F-Droid and Play checks pass |

## ✅ Definition of done

| Check | Pass condition |
|---|---|
| Behaviour | Exit test shown on a real phone |
| Tests | New logic covered; the whole suite passes |
| Privacy | P1–P12 still hold |
| Offline | Works in airplane mode, unless the feature is remote by nature |
| Docs | README and architecture match the code |

## 📎 Related

| File | Covers |
|---|---|
| [README.md](README.md) | Features, privacy summary, build |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Design, flows, open questions |
| [IMPLEMENTATION.md](IMPLEMENTATION.md) | Detailed steps, tests and progress |
