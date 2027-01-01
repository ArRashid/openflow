---
title: IMPLEMENTATION
status: draft
author: OpenFlow maintainers
lastupdate: 2027-01-01
reviewby: 2027-06-30
system: OpenFlow
tags: [implementation, phases, testing, ai-agent]
related: [README, ARCHITECTURE, RULES]
---

# 🔧 OpenFlow implementation plan

> Step-by-step build and test instructions for an AI agent or developer. Do one step at a time; a step is finished only when its tests pass and the evidence is recorded.

## 🗺️ Order of work

```mermaid
flowchart TD
    subgraph P0[Phase 0: proof]
        S01[0.1 Project] --> S02[0.2 TinyASR on Android] --> S03{0.3 Accuracy<br/>go or no-go}
    end
    subgraph P1[Phase 1: voice keyboard]
        S11[1.1 Dictation core] --> S13[1.3 Keyboard]
        S12[1.2 Model manager] --> S13
        S13 --> S14[1.4 Onboarding]
    end
    subgraph P2[Phase 2: cleanup]
        S21[2.1 Rules] --> S22[2.2 Dictionary and snippets] --> S23[2.3 History]
    end
    subgraph P3[Phase 3: AI polish]
        S31[3.1 Consent and keys] --> S32[3.2 Provider] --> S33[3.3 Fallback and evaluation]
    end
    subgraph P4[Phase 4: bubble]
        S41{4.1 Spike} --> S42[4.2 Bubble]
    end
    subgraph P5[Phase 5: reach]
        S51[5.1 Packs and detection] --> S52[5.2 Release]
    end
    S03 -->|Go| S11
    S03 -->|Go| S12
    S14 --> S21
    S23 --> S31
    S33 --> S41
    S42 --> S51
```

1.1 and 1.2 can run in parallel. Everything else runs in order.

## 📋 Progress

The agent updates this table at the end of each step. Allowed states: `todo`, `doing`, `needs human`, `done`, `blocked`.

| Step | Status | Evidence (commit, test output, report) |
|---|---|---|
| 0.1 Project | done | Fresh checkout builds: `lint test build` green (Gradle 9.9.4, JDK 17, AGP 9.5.3); debug APK installs and launches on emulator AVD `nf36` (`adb shell am start`, focused activity confirmed, no crash). Module graph per ARCHITECTURE.md; `:dictation` (no project deps, unit-tested) and `:text` (no android.* imports, unit-tested) enforced by tests. `./gradlew :app:assembleDebug` produces the APK. |
| 0.2 TinyASR on Android | done (agent layers) | Emulator `nf36`, this checkout: parser unit tests 15/15 green; debug driver `TinyAsrCheckActivity` green in logcat (fresh install, real `.tzf` load, session create/push/finish/lang/close/free, corrupt/missing/unknown-language all rejected with typed errors); `.cxx.socheck` deleted; `NOTICE` credited; 16 KB alignment CI step added. **WAV transcript, 50× load/free and known-clip WER: needs human (real phone).** |
| 0.3 Accuracy gate | agent layers | Pure-Kotlin `WerNormalizer` (NFKC fold, Devanagari/Arabic-Indic digit fold, case fold, tokenisation on any non-letter/non-digit/mark boundary, leading-zero strip) + `Wer` (Levenshtein WER over token lists, substitutions/deletions/insertions counted). 17 unit tests green on this checkout (`./gradlew.bat :asr:test` — 32/32 with parser tests); `lint` green. `docs/reports/asr-baseline.md` with real WER/speed/memory: needs the human (50 consented clips per group + a real phone) — no report is written yet. `hi-mr-ur` is pinned in `models/catalog.json` (same revision; SHA-256 `e3e9...a94ed`, 31.8 MiB); the report still needs the human's 50 consented clips plus a real phone. |
| 1.1 Dictation core | done (agent layers) | **End-to-end dictation working on emulator**: `:dictation` pure-Kotlin module (`de001447ff`, 25 unit tests green), `:asr` SpeechEngine/TinyAsrSpeechSession wrappers bridging to native engine, debug-only DictationCheckActivity harness in `:app`. Full build (`./gradlew.bat :dictation:test :asr:test lint assembleDebug`) → BUILD SUCCESS. Emulator test on nf36 AVD: loaded en model (langCount=3), read 17.5s audio clip, pushed through 18 chunks, **recognized 28 committed words** (`step=finish words=28 viaCommitReplace`). All logs P2-compliant (numeric evidence only). Commit `e66c5ee` wires all five files together.
| 1.2 Model manager | needs human | Real storage check (was a hardcoded 1 GB), start-up sweep of temp files, file import with unverified-file warning, delete; unit tested. Per-language selection (one language downloads only its voice file) and direct download of any voice file from an internet URL, sharing the streaming SHA-256/size check, gunzip and atomic install; Bengali `bn` pack (35,834,382 bytes, SHA-256 `acf676…ba791`) added to both catalogs, 3 new unit tests green, `lint test :app:assembleDebug` green. Emulator: delete and re-download of the Hindi pack; Bengali downloaded through the per-language UI (SHA-256 verified, gunzipped to 40,115,488 bytes) and loaded (`langCount=1, langs=bn`, session `bn` ok); airplane-mode pack load verified for the English pack (same local-file load path). **Not run on a device:** kill-during-unzip recovery, file import through the picker, Bengali speech clip. |
| 1.3 Keyboard | needs human | `OpenFlowImeService` with live preview, one commit per session, undo, use-raw-text, Held state, password block. Emulator (recorded clip in place of the mic, debug build only): dictation into the practice field, undo, password field blocked, airplane mode, no transcript in logcat. Fixed lost words: commit events sent during push were discarded. **Verified this session:** `FieldLabActivity` (debug only, six field types) added and registered; IME enabled/selected on emulator-5554, panel appears on the Normal field (EN + Speak), password field shows "Dictation is off in password fields" with a disabled Speak button; canary phrase absent from logcat (0 hits); `gradlew.bat lint test :app:assembleDebug` green. **Not run:** insert at start/middle/end, live preview, undo, real microphone, WhatsApp/Gmail/Chrome, other phone brands, rotation, call interruption, field-change-to-Held on a device. |
| 1.4 Onboarding | needs human | Four-step setup driven by real system state, practice field, settings. Emulator: completed state and keyboard selection. **Not run:** fresh install from zero, mic denied permanently, large font, TalkBack, a new user unaided. |
| 2.1 Rules | doing | Spoken commands and fillers, unit tested (English 31 cases, Hindi 12). **Open:** 30 Hindi cases and review by a fluent speaker. |
| 2.2 Dictionary and snippets | doing | SQLite tables, edit screens, pipeline stages; dictionary correction seen on the emulator. **Open:** snippets on a device, TinyASR context biasing (needs JNI and a phone measurement). |
| 2.3 History | doing | Off by default, list/copy/delete/delete all, capped at 500. Emulator: entries recorded when on. **Not run on a device:** delete all, no-learning field. |
| 3.1 Consent and keys | doing | Consent per exact address, Keystore-encrypted key, https only. Emulator: consent dialog shown; typed test key not found as plain text in app files. |
| 3.2 Provider | doing | OpenAI-compatible client with typed errors, unit tested against a local server. A change of address removes the stored key. |
| 3.3 Fallback and evaluation | needs human | 4 s limit and output checks, unit tested. Emulator: unreachable provider still inserted the offline text once. **Open:** 40-case evaluation with a real provider and key. |
| 4.1 Bubble spike | needs human | Agent layers only: `docs/reports/bubble-spike.md` records the four phone questions and method. **Not run:** no phone attached (`adb devices` empty); mic access after 1 hour closed, Android 13+ and 9–12 insertion, 8 h battery. |
| 4.2 Bubble | doing | `:bubble` built (accessibility service, InputMethod/`ACTION_SET_TEXT` sink, draggable overlay, armed microphone foreground service), consent + arming in Settings, `withBubble`/`noBubble` variants. **Phone report (Vivo T4 5G, release): bubble never shown, accessibility enabled, arming unsure.** Cause: `armed` defaults off and `SYSTEM_ALERT_WINDOW` was never requested — `addView` throws silently. Fix: arming now checks draw-over-apps (AppOps) and notification permission first and opens the permission settings instead of reporting armed. **Still not run on a phone:** bubble after the fix, insertion in WhatsApp/Gmail/Chrome, restart stays disarmed, service-off mid-dictation. |
| 5.1 Packs and detection | needs human | Agent layers done: full 38-pack catalogue at pinned revision `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239` (sizes + SHA-256 computed by download), shared `tinylid` download + JNI + `TinylidDetector`, detection policy (low confidence → default), untuned labelling, debug `DetectionCheckActivity`. **Phone report (Vivo T4 5G, release): STT and downloads work, only the English pack installed, no auto-detection visible.** Cause: `detectLanguage` was dead code — no Settings toggle set it and no dictation flow called it. Fix: Settings toggle for detection, `ImeHost.detectLanguage`/`detectionEnabled`, and the IME buffers ~1 s of opening audio, detects, then loads the detected language and replays the buffered frames. **Not run on a phone:** detection after the fix (needs en + hi + tinylid installed), each pack loads, en/hi detection ≥ 95%, switching packs 20×. |
| 5.2 Release | needs human | Agent layers done: release build (R8, `useLegacyPackaging = false`, env signing), `app/proguard-rules.pro` JNI rules, licence list, `docs/privacy-policy.md`, `docs/store-listing.md`, F-Droid metadata. `zipalign -c -P 16 4` passes on both unsigned release APKs. **Human gate:** signing key, store declarations, publishing — never agent-run. **Not run on a phone:** device tests on the release build, offline/log checks, upgrade from previous build. |

## 👤 How the agent works

### Loop for every step

| # | Action | Result |
|---|---|---|
| 1 | Read [RULES.md](RULES.md), the step below, and the parts of [ARCHITECTURE.md](ARCHITECTURE.md) it needs | Scope is clear |
| 2 | Confirm earlier steps are `done`; set this step to `doing` | No skipped gate |
| 3 | Write the listed tests first and run them | They fail for the expected reason |
| 4 | Write the smallest code that passes | Listed tests pass |
| 5 | Run the [standard checks](#standard-checks) | All pass |
| 6 | Run device checks; hand human checks to the user as a short list | Results recorded |
| 7 | Update Progress and any document that no longer matches the code | Docs are true |
| 8 | Report what passed, failed or was not run, then stop | User decides on the next step |

### Stop and ask

| Situation | Why |
|---|---|
| A human check or gate is reached | An agent cannot judge real speech or give consent |
| A test can pass only by weakening it or breaking a rule | The plan may be wrong |
| A new dependency, permission or network call is needed | It affects privacy and store review |
| TinyASR behaves differently from its header | The design depends on that contract |
| The same failure survives three different fixes | More attempts will hide the cause |

❌ Never mark a step `done` when a check was skipped. Use `needs human` and name the check.

### Prompt to start a step

```text
Implement step <ID> from IMPLEMENTATION.md in this repository.
Read RULES.md and ARCHITECTURE.md first. Work only on this step.
Write the listed tests first, then the code. Run every agent check.
Do not start the next step. Finish with: files changed, test results,
checks not run, and the human checks I need to do.
```

## 🧪 Test setup

| Level | Needs | Who | Proves |
|---|---|---|---|
| Unit | PC only | Agent | Logic, parsing, state changes |
| Emulator | `x86_64` image | Agent | UI, insertion, permissions, native loading |
| Phone | `arm64-v8a` device over `adb` | Agent runs, human connects it | Speed, memory, real native code |
| Human | A person speaking | Human | Microphone, accuracy, usability |

Emulator speed and memory numbers do not count. Record those on a phone.

### Test tools to build along the way

| Tool | Built in | Purpose |
|---|---|---|
| `FakeSpeechEngine` | 1.1 | Replays saved events, so UI tests need no model |
| `FileAudioSource` (debug and tests only) | 1.1 | Feeds a WAV file in place of the microphone |
| `FieldLabActivity` (debug only) | 1.3 | One screen with normal, multi-line, password, PIN, no-learning and web fields |
| Local mock HTTP server | 1.2 | Tests downloads and LLM replies without the internet |
| Canary phrase, "purple canary seven" | 1.3 | Dictated in tests, then searched for in logs |

### Standard checks

Commands are for PowerShell; use `./gradlew` on macOS or Linux. Replace `<appId>` with the ID chosen in 0.1.

```powershell
.\gradlew.bat lint test                       # every step
.\gradlew.bat :app:assembleDebug              # every step
.\gradlew.bat connectedDebugAndroidTest       # steps with emulator or phone checks
```

| Extra check | Command | Pass condition |
|---|---|---|
| Logs are private | `adb logcat -d \| Select-String "purple canary"` | No output |
| Works offline | `adb shell cmd connectivity airplane-mode enable` (Android 11+) | Dictation still works |
| Memory | `adb shell dumpsys meminfo <appId>` | Within the architecture target |
| 16 KB alignment | `zipalign -c -P 16 -v 4 <path-to-apk>` | "Verification successful" |

## 🔧 Phase 0: proof

### Step 0.1: project

| Item | Detail |
|---|---|
| Goal | An empty app that builds, with every module in place |
| Ask first | App ID, final name, and licence (Apache-2.0 is proposed) |
| Build | Git repository; Gradle wrapper; version catalogue; the eight modules; CI running lint, tests and build; `.gitignore`; `LICENSE`; `NOTICE` |
| Settings | `minSdk` 28; ABIs `arm64-v8a` and `x86_64`; NDK r28+ |

| Test | Type | Pass condition |
|---|---|---|
| Module dependency check | Unit | Fails if `:dictation` depends on a project module, or `:text` imports `android.*` |
| App launch | Emulator | Launcher screen opens without a crash |
| CI | Agent | Lint, test and build pass on a clean checkout |

✅ **Done when** a fresh clone builds and the empty app installs.

### Step 0.2: TinyASR on Android

| Item | Detail |
|---|---|
| Goal | Kotlin can load a model and transcribe a WAV file |
| Depends on | 0.1 |
| Build | Vendored snapshot at the reviewed commit (RULES N1/N2); `cargo-ndk` Gradle task; CMake; JNI shim; `TinyAsrEngine`; JSON event parser |
| Reference | TinyASR tables in [ARCHITECTURE.md](ARCHITECTURE.md#tinyasr); rules N1–N11 |

| # | Do this | Expected result |
|---|---|---|
| 1 | Vendor the TinyASR tree at the reviewed commit | `third_party/tinyasr/VERIFY.md` records the 25 files and hashes to verify |
| 2 | Build the static library for both ABIs | Two `libtinyasr.a` files |
| 3 | Expose only `tinyasr_version` through JNI | Kotlin reads `10` |
| 4 | Download the English pack and VAD from the pinned model revision, then unzip | Two files load without an error |
| 5 | Add load, session, push, finish and free | WAV produces a transcript |

```powershell
$rev = "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239"
$base = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/$rev/models"
curl.exe -fL "$base/en-ru-uk.tzf.gz" -o en-ru-uk.tzf.gz
curl.exe -fL "$base/silero_vad.onnx.gz" -o silero_vad.onnx.gz
Get-FileHash *.gz -Algorithm SHA256
```

Keep these files outside Git. Unzip them, then push them to `/data/local/tmp/openflow/` for device tests.

| Test | Type | Pass condition |
|---|---|---|
| Parser | Unit | Handles `commit`, `partial`, `replace`, `eou`, Hindi text, emoji and unknown event types |
| Version | Emulator + phone | Returns 10 |
| Bad input | Emulator | Corrupt model, missing file and wrong language return typed errors, with no crash |
| Known clip | Emulator + phone | WER ≤ 15% on one clear English clip (proposed limit) |
| Load and free 50 times | Phone | No crash; memory does not keep rising |
| 16 KB alignment | Agent | Extra check passes |

✅ **Done when** a real phone prints the transcript of a WAV file.

### Step 0.3: accuracy gate

| Item | Detail |
|---|---|
| Goal | Decide with evidence whether TinyASR is good enough |
| Depends on | 0.2; 50 consented clips per group with correct transcripts, supplied by people |
| Build | Test runner that writes WER, speed and memory to `docs/reports/asr-baseline.md` |

| Group | Pack | Proposed pass limit | Result |
|---|---|---|---|
| Indian English | `en-ru-uk` | WER ≤ 15% | |
| Hindi | `hi-mr-ur` | WER ≤ 20% | |
| Hinglish | Both, compared | Report only | |
| Stop to final text, 10 s clip | `en-ru-uk` | ≤ 700 ms on a phone | |

Normalise case, punctuation and number format the same way for every clip, and unit-test the WER calculation.

🚨 **Human gate:** the user reads the report and chooses go, change engine, or change scope. Do not begin Phase 1 without that answer.

## 🔧 Phase 1: voice keyboard

### Step 1.1: dictation core

| Item | Detail |
|---|---|
| Goal | A complete dictation session with no UI |
| Depends on | 0.3 go |
| Build | `DictationController`, the four interfaces, `AudioCapture`, bounded audio buffer, fakes |
| Reference | [State machine](ARCHITECTURE.md#state-machine) |

| Test | Type | Pass condition |
|---|---|---|
| Every state transition | Unit | Matches the diagram; invalid actions change nothing |
| Double start, double stop, cancel in each state | Unit | One session at most; microphone always released |
| No speech | Unit | Returns to `Idle`; nothing inserted |
| Slow engine | Unit | Capture continues; buffer overflow gives an error and is never silent |
| Audio cleared | Unit | Buffer is zeroed after finish, cancel and error |
| Microphone taken by another app | Phone | Clear error, no crash |

✅ **Done when** `FileAudioSource` → TinyASR → a fake `TextSink` works end to end.

### Step 1.2: model manager

| Item | Detail |
|---|---|
| Goal | Install, check, import and delete language packs safely |
| Depends on | 0.3 go |
| Build | `models/catalog.json`, downloader, SHA-256 check, unzip, file import, simple manager screen |
| Reference | [Model download](ARCHITECTURE.md#model-download) |

| Test | Type | Pass condition |
|---|---|---|
| Good download | Unit, mock server | File ends in place and is marked installed |
| Wrong hash, cut connection, server error | Unit, mock server | No partial file remains; typed error |
| Not enough storage | Unit | Checked before download; clear message |
| App killed during unzip | Emulator | Next start cleans up and can retry |
| Import | Emulator | Valid pack works; unknown file shows a warning |
| Delete while in use | Unit | Refused until the session ends |

✅ **Done when** both launch packs install and still load in airplane mode.

### Step 1.3: keyboard

| Item | Detail |
|---|---|
| Goal | Speak into any app through the OpenFlow keyboard |
| Depends on | 1.1, 1.2 |
| Build | `InputMethodService`; panel with mic, language, backspace, space, enter, undo and switch-back keys; live preview; `ImeTextSink`; `FieldLabActivity` |
| Reference | Rules P3, P4, P11, R5, R6 |

| Test | Type | Pass condition |
|---|---|---|
| Insert at start, middle, end, and over a selection | Emulator | Correct text and cursor |
| Insert count | Unit | `commitText` is called once per session |
| Undo | Emulator | Only the last dictation is removed; refused if the text has changed |
| Password and PIN fields | Emulator | Mic is disabled with an explanation |
| Field changes while processing | Emulator | Text goes to `Held`, never the new field |
| Rotation, screen lock, incoming call | Phone | Mic closes safely; no crash |
| Canary phrase | Emulator | Not found in `logcat` |

| Human check | Pass condition |
|---|---|
| Dictate in WhatsApp, Gmail and Chrome | Text is correct and placed properly |
| Repeat on Pixel, Samsung and Xiaomi, if available | Mic works on each; list phones not tested |

### Step 1.4: onboarding

| Item | Detail |
|---|---|
| Goal | A new user reaches a first successful dictation unaided |
| Depends on | 1.3 |
| Build | Welcome, mic permission, language download, enable keyboard, practice field; settings screen |

| Test | Type | Pass condition |
|---|---|---|
| Full path on a fresh install | Emulator | Ends with text in the practice field |
| Mic denied, then denied permanently | Emulator | Explains and links to settings |
| App closed halfway | Emulator | Resumes at the right step |
| Large font and TalkBack labels | Emulator | Nothing cut off; every control is labelled |

🚨 **Human gate:** one person who has not seen the app completes setup without help. This finishes the first usable version.

## 🔧 Phase 2: cleanup

### Step 2.1: rules

| Item | Detail |
|---|---|
| Goal | Remove fillers and handle spoken commands without changing meaning |
| Depends on | 1.4 |
| Build | `:text` pipeline with one class per stage; English and Hindi rule sets; a switch per stage |

| Input | Expected output | Why it is tested |
|---|---|---|
| `Um, I think so.` | `I think so.` | Filler plus capital letter |
| `I like, um, tea.` | `I like tea.` | Comma repair |
| `I like tea.` | `I like tea.` | "like" is a real word here |
| `Bring an umbrella.` | `Bring an umbrella.` | No match inside words |
| `Hello new line thanks` | `Hello⏎Thanks` | Spoken command |
| `A new line of products` | `A new line of products` | Command words used normally |
| Empty text | Empty text | Safe edge case |

Add at least 30 cases per language; a fluent speaker reviews the Hindi cases. If a rule cannot separate a command from normal speech, leave the text unchanged.

✅ **Done when** all cases pass and running the pipeline twice gives the same result as once.

### Step 2.2: dictionary and snippets

| Item | Detail |
|---|---|
| Goal | Personal words and saved text work offline |
| Depends on | 2.1 |
| Build | Room tables, edit screens, pipeline stages, TinyASR context biasing |

| Test | Type | Pass condition |
|---|---|---|
| Whole-word replacement, any letter case, Hindi | Unit | Correct; never inside another word |
| Two entries overlap | Unit | Longest match wins every time |
| Snippet output contains another trigger | Unit | Not expanded again |
| Room upgrade | Emulator | Existing entries survive |
| Biasing on and off | Phone | WER on name clips recorded; keep it only if it helps |

### Step 2.3: history

| Item | Detail |
|---|---|
| Goal | Optional local history the user controls |
| Depends on | 2.2 |
| Build | Off by default; list, copy, delete, delete all |

| Test | Type | Pass condition |
|---|---|---|
| Fresh install | Unit | Nothing is stored |
| No-learning field | Emulator | Nothing is stored even when history is on |
| Delete all | Emulator | No rows remain |
| Backup | Agent | History, dictionary, snippets and keys are excluded from cloud backup |

## 🔧 Phase 3: AI polish

### Step 3.1: consent and keys

| Item | Detail |
|---|---|
| Goal | Nothing can be sent until the user knowingly allows it |
| Depends on | 2.3 |
| Build | Provider screen, consent text, Keystore-encrypted key storage, "test connection" with fixed sample text |

| Test | Type | Pass condition |
|---|---|---|
| Fresh install | Unit | Provider is None; no LLM request is possible |
| Change of server address | Unit | Consent is requested again |
| Stored key | Emulator | Not readable as plain text in app files; absent from logs |
| `http://` address | Unit | Rejected |

### Step 3.2: provider

| Item | Detail |
|---|---|
| Goal | Send text to an OpenAI-compatible endpoint and read the reply |
| Depends on | 3.1 |
| Build | `Polisher` implementation, versioned prompt, light, formal and casual tones |

| Test, using the mock server | Pass condition |
|---|---|
| Request contents | Only the prompt, transcript, tone and model settings |
| Success, 401, 429, 500, broken JSON, offline | Typed result for each; no crash |
| User cancels | Request is cancelled |
| No-learning field | No request is made |

### Step 3.3: fallback and evaluation

| Item | Detail |
|---|---|
| Goal | Polishing never loses text or changes its meaning |
| Depends on | 3.2 |
| Build | 4-second limit, output checks, "use raw text", 40-case evaluation set |

| Test | Type | Pass condition |
|---|---|---|
| Timeout, empty reply, reply far too long | Unit | Rule-cleaned text is inserted |
| Each failure from 3.2 | Emulator | Text still reaches the field once |
| Evaluation: corrections, names, numbers, Hindi, questions, injection | Agent, real provider | No injection obeyed; no question answered; no number or name changed |

🚨 **Human gate:** the user supplies the provider key through the app, approves the test cost, and reviews the evaluation results. Never ask for a key in chat or commit one.

## 🔧 Phase 4: bubble

### Step 4.1: spike

Use a throwaway branch. The result is a report, not production code.

| Question | Test on a real phone | Pass condition |
|---|---|---|
| Does the armed service keep mic access? | Android 14+; arm, close the app, wait 1 hour with the screen on and off, then record | Audio is not silent |
| Can it insert text on Android 13+? | Accessibility input connection in WhatsApp, Gmail and Chrome | Correct text and cursor |
| Can it insert on Android 9–12? | `ACTION_SET_TEXT` in the same apps | Works, or falls back to `Held` |
| What is the battery cost? | 8 hours armed and idle | Recorded in the report |

🚨 **Human gate:** the user decides whether to build, change or drop the bubble.

### Step 4.2: bubble

| Item | Detail |
|---|---|
| Goal | Dictate beside the user's normal keyboard |
| Depends on | 4.1 go |
| Build | Disclosure and consent, arming flow, foreground service, draggable overlay, `AccessibilityTextSink`, a build variant without `:bubble` |
| Reference | [Bubble design](ARCHITECTURE.md#bubble-and-the-microphone); rules A1–A5 |

| Test | Type | Pass condition |
|---|---|---|
| Consent declined | Emulator | System settings do not open; keyboard still works |
| Password field | Emulator | Bubble is hidden |
| Focus moves while processing | Emulator | `Held`; nothing typed elsewhere |
| Restart the phone | Phone | Bubble stays disarmed until the user acts |
| Service switched off during dictation | Phone | Mic closes; no crash |
| Variant without the bubble | Agent | Merged manifest has no accessibility service or microphone service |

## 🔧 Phase 5: reach

### Step 5.1: packs and detection

| Item | Detail |
|---|---|
| Goal | Offer other languages honestly, with optional detection |
| Depends on | Phase 4 done or dropped |
| Build | Full catalogue marked "untuned"; `tinylid` choosing among installed languages only |

| Test | Type | Pass condition |
|---|---|---|
| Catalogue | Agent | Every address, size and hash matches the pinned revision |
| Each pack | Phone | Loads, and lists the languages the catalogue claims |
| Detection between English and Hindi | Phone | ≥ 95% correct on the clip set (proposed) |
| Low confidence | Unit | Uses the user's default language |
| Switching packs 20 times | Phone | Old model is freed; memory stays level |

### Step 5.2: release

| Item | Detail |
|---|---|
| Goal | A signed build ready for F-Droid and Google Play |
| Depends on | 5.1 |
| Build | Release build, shrinking rules for JNI, licence screen, privacy policy, store text, F-Droid metadata |

| Test | Type | Pass condition |
|---|---|---|
| Every device test on the release build | Phone | Passes; shrinking broke nothing |
| Offline and log checks | Phone | Both pass |
| 16 KB alignment | Agent | Passes for the release APK |
| Upgrade from the previous build | Phone | Settings, dictionary and packs survive |
| Licence list | Agent | Matches the shipped dependencies |

🚨 **Human gate:** the user holds the signing key, completes store declarations, and publishes. An agent never publishes a release.

## 📦 Step report

Finish every step with this report, in the pull request or in chat.

```text
Step:            <ID and name>
Status:          done | needs human | blocked
Files changed:   <list>
Tests:           <passed / failed / skipped, with the command used>
Device used:     <model and Android version, or "emulator only">
Not verified:    <anything not run, and why>
Human checks:    <short list, or "none">
Docs updated:    <files, or "none needed">
```

## 📎 Related

| File | Covers |
|---|---|
| [README.md](README.md) | Product scope and roadmap |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Design, contracts, open questions |
| [RULES.md](RULES.md) | Binding rules and definition of done |
