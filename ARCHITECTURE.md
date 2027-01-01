---
title: ARCHITECTURE
status: draft
author: OpenFlow maintainers
lastupdate: 2026-12-31
reviewby: 2027-12-31
system: OpenFlow
tags: [architecture, android, speech-to-text, tinyasr]
related: [README, RULES, IMPLEMENTATION]
---

# 🧩 OpenFlow architecture

> How OpenFlow turns speech into text inside other apps. This is the target design; unproven parts are listed under [Open questions](#open-questions).
>
> **Where the code differs today:** screens use framework Android views (not Compose), storage is `SQLiteOpenHelper` and `SharedPreferences` (not Room or DataStore), which adds no runtime dependencies. The model downloader lives in `:data`, not `:asr`. `:text` takes no dependency on `:dictation`; `:app` adapts it. `:ui` holds the colours, theme, icons and view styling shared by `:app`, `:ime` and `:bubble`, and depends on no module. `:bubble` holds the accessibility service, overlay and armed microphone foreground service (agent layers; phone checks pending).

## 🎯 In one line

Two thin input surfaces (keyboard and bubble) share one dictation engine: **capture → TinyASR → offline cleanup → optional LLM → insert once**.

| Decision | Choice |
|---|---|
| Speech-to-text | TinyASR, on the phone, via its C API |
| Main surface | Voice keyboard (IME) |
| Second surface | Floating bubble (Accessibility service), opt-in |
| Cleanup | Offline rules always; LLM opt-in |
| App stack | Kotlin, Compose, coroutines, Room, DataStore |
| Launch languages | English, Hindi, Bengali |

## 🗺️ Diagram

```mermaid
flowchart TB
    subgraph S[Input surfaces]
        IME[Voice keyboard]
        BUB[Floating bubble]
    end
    subgraph C[Dictation core]
        CTL[DictationController<br/>state machine]
        MIC[AudioCapture<br/>16 kHz mono float]
        ASR[SpeechEngine]
        TXT[TextPipeline<br/>offline rules]
        POL[Polisher<br/>optional]
    end
    subgraph N[Native]
        JNI[C++ JNI shim]
        TA[libtinyasr.a<br/>Rust]
    end
    subgraph D[On-device storage]
        MOD[Model files]
        DB[(Room: dictionary,<br/>snippets, history)]
        PREF[DataStore: settings]
    end
    IME --> CTL
    BUB --> CTL
    CTL --> MIC --> ASR
    CTL --> TXT --> POL
    ASR --> JNI --> TA
    MOD --> TA
    DB --> TXT
    PREF --> CTL
    POL -.opt-in.-> LLM[LLM provider<br/>local or remote]
    HF[Hugging Face] -.model download.-> MOD
```

## 🧩 Components

Arrows between modules point one way: features depend on `:dictation`, never the reverse.

| Module | Owns | Depends on |
|---|---|---|
| `:app` | Onboarding, settings, model manager screen, dependency wiring | All |
| `:ime` | `InputMethodService`, keyboard panel, `InputConnection` insertion | `:dictation` |
| `:bubble` | `AccessibilityService`, overlay, microphone foreground service | `:dictation` |
| `:dictation` | State machine, audio capture, interfaces for the modules below | None |
| `:asr` | TinyASR build, JNI shim, event parsing, model download and checks | `:dictation` |
| `:text` | Cleanup rules. Pure Kotlin, no Android imports | `:dictation` |
| `:llm` | Prompt, providers, timeout, output checks | `:dictation` |
| `:data` | Room, DataStore, encrypted API keys | `:dictation` |

```text
OpenFlow/
├── app/  ime/  bubble/  dictation/  text/  llm/  data/
├── asr/
│   └── src/main/cpp/          # JNI shim + CMake
├── third_party/tinyasr/       # vendored snapshot, reviewed commit
├── models/catalog.json        # pack → languages, URL, size, SHA-256
├── testdata/                  # consented or public-domain clips only
└── README.md  ARCHITECTURE.md  RULES.md
```

### Interfaces in `:dictation`

| Interface | Contract |
|---|---|
| `SpeechEngine` | Opens a session for exactly one language; takes PCM, emits preview and final events |
| `TextPipeline` | Raw text in, cleaned text out; deterministic and offline |
| `Polisher` | Cleaned text in, polished text or a typed failure out; never throws to the UI |
| `TextSink` | Inserts text once into the field where dictation began, or reports why it could not |

## 🔄 Key flows

### Dictation with the keyboard

```mermaid
sequenceDiagram
    actor U as User
    participant K as Voice keyboard
    participant C as Controller
    participant A as TinyASR
    participant T as Cleanup
    participant X as Target app
    U->>K: Tap or hold mic
    K->>C: start(field, language)
    loop Every audio chunk
        C->>A: session_push(pcm)
        A-->>K: commit / partial (preview only)
    end
    U->>K: Tap or release
    C->>A: session_finish()
    A-->>C: Final words
    C->>T: Rules, then LLM if enabled
    T-->>C: Clean text
    C->>X: commitText() once
    K->>U: Offer undo / use raw text
```

The preview stays in our own panel. Rewriting live text inside other apps is fragile, so the target app receives one insertion.

### State machine

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Preparing: start
    Preparing --> Listening: model and mic ready
    Preparing --> Failed: no permission, model or mic
    Listening --> Finalizing: stop
    Listening --> Idle: cancel
    Finalizing --> Processing: final transcript
    Finalizing --> Idle: no speech
    Finalizing --> Failed: engine error
    Processing --> Inserting: clean text
    Inserting --> Idle: inserted
    Inserting --> Held: field changed or closed
    Held --> Idle: user copies or discards
    Failed --> Idle: dismissed
```

`Held` matters: if focus moves, text is kept for copying and is never typed into the wrong field.

### Cleanup pipeline

| Order | Stage | Example | Default |
|---|---|---|---|
| 1 | Spoken commands | "new line" → line break | On |
| 2 | Filler removal, per language | "um, I think" → "I think" | On |
| 3 | Personal dictionary | "abdoor" → "Abdur" | On |
| 4 | Snippets | "my address" → saved text | On |
| 5 | LLM polish | "Tuesday, no, Wednesday" → "Wednesday" | Off |
| 6 | Output check | Empty, far longer, or timed out → use stage 4 text | With stage 5 |

Dictionary words are also passed to TinyASR through `tinyasr_session_set_context`, which biases recognition toward them. The benefit still needs measuring.

### LLM polish

| Provider | Data leaves the phone? | Phase |
|---|---|---|
| None | No | Default |
| OpenAI-compatible HTTPS endpoint, user's key or own server | Yes, text only | 3 |
| On-device model | No | After a spike; runtime undecided |

```mermaid
flowchart LR
    A[Rule-cleaned text] --> B{Provider set and<br/>field allows it?}
    B -->|No| Z[Insert rule text]
    B -->|Yes| C[LLM call, 4 s limit]
    C --> D{Valid output?}
    D -->|Yes| E[Insert polished text]
    D -->|No, error or timeout| Z
```

### Bubble and the microphone

Android does not let a background app create a microphone foreground service, and holding the overlay permission is not an exemption. The user therefore arms the bubble first.

```mermaid
flowchart TD
    A[User arms bubble in app<br/>or taps our notification] --> B[Microphone foreground service starts<br/>mic still closed]
    B --> C[Bubble shown when a text field is focused]
    C --> D[User taps bubble]
    D --> E[Mic opens, dictation runs]
    E --> F[Mic closes, text inserted]
    F --> C
    B --> G[User disarms or phone restarts<br/>service ends]
```

| Android version | How the bubble inserts text |
|---|---|
| 13+ (API 33) | Accessibility `InputMethod` connection with `FLAG_INPUT_METHOD_EDITOR` |
| 9–12 | `ACTION_SET_TEXT`, merging around the cursor |
| Any, if both fail | `Held` state with a copy button |

### Model download

```mermaid
flowchart LR
    A[Pick language] --> B[Download .tzf.gz<br/>from pinned revision]
    B --> C{SHA-256 matches<br/>catalog?}
    C -->|No| X[Delete, show error]
    C -->|Yes| D[Unzip to temp file]
    D --> E{TinyASR loads it?}
    E -->|No| X
    E -->|Yes| F[Rename into place]
```

Packs live in app-private `noBackupFilesDir`. Users can also import a pack from a file, so the app works without ever going online.

## 📚 Interfaces & config

### TinyASR

| Fact | Value |
|---|---|
| Code | `github.com/dkaraush/tinyasr`, Apache-2.0 |
| Models | `huggingface.co/TelegramMessenger/TinyASR`, Apache-2.0 |
| Commit reviewed | `c2e03f26442ab2e4b9e14c3919a85eede2f86d84` |
| Model revision reviewed | `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239` |
| Library API version | 10 |
| Audio input | 16 kHz, mono, float, range −1 to 1 |
| Output | UTF-8 JSON owned by the session, valid until its next call |
| Android bindings | None in the repository; we write the JNI shim |

| File | Purpose | Compressed size |
|---|---|---|
| `en-ru-uk.tzf.gz` | English recogniser | 31.9 MiB |
| `hi-mr-ur.tzf.gz` | Hindi recogniser | 30.4 MiB |
| `bn.tzf.gz` | Bengali recogniser | 34.2 MiB |
| `silero_vad.onnx.gz` | Speech detection, required | 1.8 MiB |
| `tinypar.tpar.gz` | Paragraph breaks, optional | 0.7 MiB |
| `tinylid.bin.gz` | Language detection, Phase 5 | 3.7 MiB |

| Session event | What we do |
|---|---|
| `commit` | Append final words |
| `partial` | Replace the previous unfinished words in the preview |
| `replace` | Replace all committed words (sent at finish when `tinypar` is loaded) |
| `eou` | End of sentence detected; ignored in v1, later used for hands-free stop |

### Native build and threading

| Topic | Design |
|---|---|
| Build | `cargo-ndk` builds `libtinyasr.a` with `--features c-api`; CMake links it into `libopenflow_asr.so` |
| ABIs | `arm64-v8a`, plus `x86_64` for emulators |
| JNI strings | Return UTF-8 as `byte[]`; `NewStringUTF` expects a different encoding |
| Capture thread | Reads `AudioRecord` into a bounded buffer; never waits for inference |
| Inference thread | One dedicated thread makes every TinyASR call, pinned to the big cores |
| Worker threads | `tinyasr_set_threads(big core count)`, following the header's advice |
| Model lifetime | Load on first use, keep while in use, free after 2 idle minutes or on memory pressure |

### Android permissions

| Permission or service | Why | When requested |
|---|---|---|
| `RECORD_AUDIO` | Dictation | Onboarding; a keyboard cannot show the prompt itself |
| `INTERNET` | Model download, opt-in LLM | Install time |
| `FOREGROUND_SERVICE_MICROPHONE` | Bubble | Declared; used when armed |
| `POST_NOTIFICATIONS` | Bubble status, Android 13+ | When enabling the bubble |
| Accessibility service | Bubble finds the field and inserts text | When enabling the bubble, after our disclosure |

### Performance targets

These are goals to test, not measurements.

| Metric | Target on a mid-range phone |
|---|---|
| Model load, cold | ≤ 1 s |
| Stop to inserted text, 10 s of speech, no LLM | ≤ 700 ms |
| Process memory with one model loaded | ≤ 250 MiB |
| Dropped audio while dictating | 0 frames |

## ⚖️ Trade-offs & constraints

| Decision | Rejected option | Why |
|---|---|---|
| Native Kotlin | Flutter, React Native | IME, Accessibility and JNI are all platform code |
| Keyboard before bubble | Bubble first | Needs fewer permissions and avoids the Play accessibility review |
| Voice-only keyboard | Full typing keyboard | Good keyboards already exist; we return to the user's own |
| Insert once at the end | Stream into the field | Avoids cursor and undo bugs across apps |
| C++ shim over the C API | Rust `jni` crate | The C header is TinyASR's documented interface |
| Download packs | Bundle in the APK | About 30 MiB each; most users need one or two |
| Same process as the UI | Separate `:asr` process | Simpler, but see the crash risk below |

| Constraint or risk | Effect | Response |
|---|---|---|
| One language per session | Weak Hinglish | Manual language key; test an English/Hindi clip set |
| TinyASR is built with `panic = "abort"` | A native panic kills the keyboard process | Validate inputs; move to a separate process if crashes occur |
| TinyASR is weeks old | API and formats may change | Pin commit and models; hide behind `SpeechEngine` |
| Play accessibility policy | Needs disclosure, consent, declaration and video | Ship a Play build without `:bubble` if rejected |
| Play 16 KB page rule | Unaligned libraries are blocked | NDK r28+; check alignment in CI |

### Open questions

| # | Question | Blocks | How to settle it |
|---|---|---|---|
| 1 | Does TinyASR build and run well through `cargo-ndk`? | Phase 0 | Transcribe one WAV on a real phone |
| 2 | How accurate is it on Indian English, Hindi and Hinglish? | Phase 1 | 50 consented clips per group; record WER |
| 3 | Can the keyboard capture audio reliably across phone brands? | Phase 1 | Test Pixel, Samsung and Xiaomi |
| 4 | Does the armed service keep mic access on Android 14+? | Phase 4 | Spike with the app closed for 1 hour |
| 5 | Which on-device LLM runtime, if any? | Later | Compare speed, memory and quality |
| 6 | Is the name "OpenFlow" free to use? | Release | Trademark and store search |

## ❌ Invariants

| # | Always true |
|---|---|
| 1 | Audio never touches disk or network |
| 2 | Dictation works in airplane mode once a pack is installed |
| 3 | Only the user's tap or hold opens the microphone |
| 4 | Password fields never accept dictation |
| 5 | Text goes only into the field where dictation started |
| 6 | An LLM failure never loses text |
| 7 | One session has one language and at most one runs at a time |
| 8 | Only `:asr` knows TinyASR exists |

[RULES.md](RULES.md) turns these into coding and review rules.

## 📎 Related

| Source | Covers |
|---|---|
| [README.md](README.md) | Features, build, roadmap |
| [RULES.md](RULES.md) | Rules, tests, build order |
| [IMPLEMENTATION.md](IMPLEMENTATION.md) | Build and test steps by phase |
| [tinyasr.h](https://github.com/dkaraush/tinyasr/blob/main/include/tinyasr.h) | C API contract, threading advice |
| [Foreground service limits](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start) | Why the bubble must be armed |
| [Accessibility InputMethod](https://developer.android.com/reference/android/accessibilityservice/InputMethod) | Bubble insertion on Android 13+ |
| [Play accessibility policy](https://support.google.com/googleplay/android-developer/answer/10964491) | Disclosure and declaration |
| [16 KB page sizes](https://developer.android.com/guide/practices/page-sizes) | Native library alignment |
